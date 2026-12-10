package com.apgift.delivery.record;

import com.apgift.common.audit.AuditLogService;
import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.util.BusinessTime;
import com.apgift.common.util.Money;
import com.apgift.delivery.api.DeliveryContracts.DeliveryCheck;
import com.apgift.delivery.api.DeliveryValidationService;
import com.apgift.delivery.courier.Courier;
import com.apgift.delivery.courier.CourierService;
import com.apgift.delivery.record.DeliveryDtos.CostRequest;
import com.apgift.delivery.record.DeliveryDtos.CourierAssignmentRequest;
import com.apgift.delivery.record.DeliveryDtos.DeliveryCounts;
import com.apgift.delivery.record.DeliveryDtos.DeliveryDetail;
import com.apgift.delivery.record.DeliveryDtos.DeliveryList;
import com.apgift.delivery.record.DeliveryDtos.DeliveryRow;
import com.apgift.delivery.record.DeliveryDtos.EventView;
import com.apgift.delivery.record.DeliveryDtos.ScheduleRequest;
import com.apgift.delivery.record.DeliveryDtos.StatusRequest;
import com.apgift.delivery.record.DeliveryDtos.UpdateRequest;
import com.apgift.orders.api.OrderContracts;
import com.apgift.orders.api.OrderContracts.OrderLine;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.api.OrderLifecycleService;
import com.apgift.orders.api.OrderQueryService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Delivery records, courier handoff, manual status updates and courier cost (A11). The order lifecycle stays with
 * Module 4: handing a parcel to a courier sends DISPATCHED and a delivered parcel sends DELIVERED through
 * {@link OrderLifecycleService#recordDeliveryEvent}, in the same transaction, so a refused order transition (for
 * example a pending design approval) rolls the delivery change back.
 */
@Service
public class DeliveryService {

    /** Order statuses that need delivery work (confirmed and not closed) plus recently completed ones. */
    static final List<String> ACTIVE_ORDER_STATUSES = List.of("CONFIRMED", "PREPARING", "READY_FOR_DISPATCH",
            "DISPATCHED");
    static final List<String> LISTED_ORDER_STATUSES = List.of("CONFIRMED", "PREPARING", "READY_FOR_DISPATCH",
            "DISPATCHED", "COMPLETED", "CANCELLED");
    private static final Set<String> CLOSED_ORDER = Set.of("CANCELLED", "DECLINED");

    private final DeliveryRepository deliveries;
    private final DeliveryEventRepository events;
    private final CourierService couriers;
    private final OrderQueryService orders;
    private final OrderLifecycleService lifecycle;
    private final DeliveryValidationService validation;
    private final BusinessTime time;
    private final AuditLogService audit;

    public DeliveryService(DeliveryRepository deliveries, DeliveryEventRepository events, CourierService couriers,
            OrderQueryService orders, OrderLifecycleService lifecycle, DeliveryValidationService validation,
            BusinessTime time, AuditLogService audit) {
        this.deliveries = deliveries;
        this.events = events;
        this.couriers = couriers;
        this.orders = orders;
        this.lifecycle = lifecycle;
        this.validation = validation;
        this.time = time;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ queries

    public record Filter(String q, String status, Long courierId, LocalDate from, LocalDate to) {
    }

    @Transactional(readOnly = true)
    public DeliveryList list(Filter f) {
        List<OrderSummary> list = orders.deliveryOrders(LISTED_ORDER_STATUSES);
        Map<Long, Delivery> records = deliveries.findByOrderIdIn(list.stream().map(OrderSummary::orderId).toList())
                .stream().collect(Collectors.toMap(Delivery::getOrderId, Function.identity()));
        LocalDate today = time.today();
        List<DeliveryRow> all = list.stream()
                // closed orders are listed only when a delivery record exists (history)
                .filter(o -> ACTIVE_ORDER_STATUSES.contains(o.status()) || records.containsKey(o.orderId()))
                .map(o -> row(o, records.get(o.orderId()))).toList();
        DeliveryCounts counts = new DeliveryCounts(
                all.stream().filter(r -> Set.of("PENDING", "SCHEDULED").contains(r.deliveryStatus())
                        && r.confirmedDate() != null && !r.confirmedDate().isBefore(today)).count(),
                all.stream().filter(r -> "READY_FOR_DISPATCH".equals(r.orderStatus())
                        && !DeliveryStatus.WITH_COURIER.stream().map(Enum::name).toList().contains(r.deliveryStatus()))
                        .count(),
                all.stream().filter(r -> DeliveryStatus.WITH_COURIER.stream().map(Enum::name).toList()
                        .contains(r.deliveryStatus())).count(),
                all.stream().filter(r -> DeliveryStatus.ISSUES.stream().map(Enum::name).toList()
                        .contains(r.deliveryStatus())).count(),
                all.stream().filter(r -> "PENDING".equals(r.deliveryStatus())).count());
        String q = f.q() == null || f.q().isBlank() ? null : f.q().trim().toLowerCase(Locale.ROOT);
        List<DeliveryRow> rows = all.stream()
                .filter(r -> q == null || r.orderReference().toLowerCase(Locale.ROOT).contains(q)
                        || r.recipientName() != null && r.recipientName().toLowerCase(Locale.ROOT).contains(q))
                .filter(r -> f.status() == null || f.status().isBlank() || f.status().equals(r.deliveryStatus()))
                .filter(r -> f.courierId() == null || f.courierId().equals(r.courierId()))
                .filter(r -> f.from() == null || date(r) != null && !date(r).isBefore(f.from()))
                .filter(r -> f.to() == null || date(r) != null && !date(r).isAfter(f.to()))
                .sorted(Comparator.comparing(DeliveryService::date, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(DeliveryRow::orderReference))
                .toList();
        return new DeliveryList(counts, rows);
    }

    @Transactional(readOnly = true)
    public DeliveryDetail detail(String reference) {
        OrderSummary o = deliveryOrder(reference);
        Delivery d = deliveries.findByOrderId(o.orderId()).orElse(null);
        return detail(o, d);
    }

    // ------------------------------------------------------------------ commands

    /** Creates the delivery record of an order; returns the existing one when it is already there. */
    @Transactional
    public DeliveryDetail create(String reference) {
        OrderSummary o = deliveryOrder(reference);
        return detail(o, ensure(o));
    }

    @Transactional
    public DeliveryDetail schedule(String reference, ScheduleRequest r) {
        OrderSummary o = deliveryOrder(reference);
        Delivery d = lockOrCreate(o, r.version());
        requireOpen(o, d);
        if (d.getHandedOverAt() != null) {
            throw new BusinessRuleException("ALREADY_WITH_COURIER",
                    "The parcel has already been handed to a courier; the delivery date can no longer be changed.");
        }
        // keeping the order's already-confirmed date: later Saturday/Sunday/holiday setting changes do not block it
        LocalDate alreadyConfirmed = d.getConfirmedDate() != null ? d.getConfirmedDate() : o.confirmedDeliveryDate();
        LocalDate date = validation.validateConfirmedDate(new DeliveryCheck(o.deliveryAreaId(), null, null,
                r.confirmedDate(), variantIds(o), List.of(), 0), alreadyConfirmed).date();
        Instant now = time.now();
        DeliveryStatus from = d.getStatus();
        d.schedule(date);
        if (from == DeliveryStatus.PENDING || from == DeliveryStatus.DELAYED) {
            d.moveTo(DeliveryStatus.SCHEDULED, now);
        }
        String message = blank(r.customerMessage()) ? "Delivery scheduled for " + date + "."
                : r.customerMessage().trim();
        d.latestUpdate(message, trim(r.internalNote()));
        deliveries.saveAndFlush(d);
        event(d, DeliveryEvent.Type.SCHEDULED, from, d.getStatus(), message, trim(r.internalNote()), now);
        return detail(o, d);
    }

    @Transactional
    public DeliveryDetail assignCourier(String reference, CourierAssignmentRequest r) {
        OrderSummary o = deliveryOrder(reference);
        Delivery d = lockOrCreate(o, r.version());
        requireOpen(o, d);
        Courier courier = couriers.require(r.courierId());
        if (!courier.isActive() && !courier.getId().equals(d.getCourierId())) {
            throw new BusinessRuleException("COURIER_INACTIVE", "This courier is no longer active.");
        }
        String tracking = trim(r.trackingReference());
        d.assignCourier(courier.getId(), courier.getName(), tracking);
        deliveries.saveAndFlush(d);
        String message = d.getHandedOverAt() == null ? null : "Courier details updated: " + courier.getName()
                + (tracking == null ? "" : ", reference " + tracking) + ".";
        event(d, DeliveryEvent.Type.COURIER_ASSIGNED, d.getStatus(), d.getStatus(), message,
                "Courier " + courier.getName() + (tracking == null ? "" : " / " + tracking)
                        + (blank(r.internalNote()) ? "" : ". " + r.internalNote().trim()), time.now());
        return detail(o, d);
    }

    @Transactional
    public DeliveryDetail changeStatus(String reference, StatusRequest r) {
        DeliveryStatus to = parse(r.status());
        OrderSummary o = deliveryOrder(reference);
        Delivery d = lockOrCreate(o, r.version());
        DeliveryStatus from = d.getStatus();
        if (to == DeliveryStatus.CANCELLED && CLOSED_ORDER.contains(o.status()) && from != DeliveryStatus.CANCELLED
                && d.getHandedOverAt() == null) {
            // the order was cancelled in Module 4: close the delivery record as well
            return finishMove(o, d, from, to, r, time.now());
        }
        requireOpen(o, d);
        if (!DeliveryStatus.mayMove(from, to, d.getHandedOverAt() != null)) {
            throw new BusinessRuleException("DELIVERY_TRANSITION_NOT_ALLOWED",
                    "A delivery cannot move from " + from.label() + " to " + to.label() + ".");
        }
        Instant now = time.now();
        Instant at = r.occurredAt() == null ? now : r.occurredAt();
        if (at.isAfter(now.plusSeconds(60))) {
            throw new BusinessRuleException("FUTURE_TIME", "The time of an update cannot be in the future.");
        }
        if (to == DeliveryStatus.SCHEDULED && d.getConfirmedDate() == null) {
            throw new BusinessRuleException("DATE_REQUIRED", "Confirm a delivery date first.");
        }
        if (to == DeliveryStatus.HANDED_TO_COURIER) {
            if (d.getCourierId() == null) {
                throw new BusinessRuleException("COURIER_REQUIRED", "Record the courier before the handoff.");
            }
            if (!Set.of("READY_FOR_DISPATCH", "DISPATCHED").contains(o.status())) {
                throw new BusinessRuleException("ORDER_NOT_READY",
                        "Mark the order Ready for Dispatch before handing it to the courier.");
            }
            // Module 4: DISPATCHED (issues stock, checks design approval). Repeats are ignored there.
            lifecycle.recordDeliveryEvent(o.reference(), OrderContracts.DeliveryEvent.DISPATCHED,
                    "Handed to " + d.getCourierName() + ".");
        }
        if (to == DeliveryStatus.DELIVERED) {
            lifecycle.recordDeliveryEvent(o.reference(), OrderContracts.DeliveryEvent.DELIVERED, "Delivered.");
        }
        return finishMove(o, d, from, to, r, at);
    }

    /** A manual courier update without a status change (for example "parcel at the local dispatch point"). */
    @Transactional
    public DeliveryDetail addUpdate(String reference, UpdateRequest r) {
        if (blank(r.customerMessage()) && blank(r.internalNote())) {
            throw new BusinessRuleException("UPDATE_REQUIRED", "Enter an update for the customer or an internal note.");
        }
        OrderSummary o = deliveryOrder(reference);
        Delivery d = lockOrCreate(o, null);
        requireOpen(o, d);
        d.latestUpdate(trim(r.customerMessage()), trim(r.internalNote()));
        deliveries.saveAndFlush(d);
        event(d, DeliveryEvent.Type.UPDATE, d.getStatus(), d.getStatus(), trim(r.customerMessage()),
                trim(r.internalNote()), time.now());
        return detail(o, d);
    }

    /** Actual courier cost, private to the owner; read by Module 7 order costing. */
    @Transactional
    public DeliveryDetail recordCost(String reference, CostRequest r) {
        OrderSummary o = deliveryOrder(reference);
        Delivery d = lockOrCreate(o, r.version());
        if (d.getCourierId() == null) {
            throw new BusinessRuleException("COURIER_REQUIRED", "Record the courier before its cost.");
        }
        BigDecimal amount = r.amount();
        if (amount.signum() < 0 || amount.stripTrailingZeros().scale() > 2 || amount.compareTo(MAX_COST) > 0) {
            throw new BusinessRuleException("INVALID_AMOUNT",
                    "Enter a courier cost between 0.00 and 999999.99 with at most 2 decimals.");
        }
        amount = Money.of(amount);
        BigDecimal previous = d.getCourierCost();
        if (previous != null && blank(r.reason())) {
            throw new BusinessRuleException("REASON_REQUIRED", "Enter a reason for changing the recorded cost.");
        }
        if (previous != null && previous.compareTo(amount) == 0) {
            return detail(o, d);
        }
        Instant now = time.now();
        d.recordCost(amount, now);
        deliveries.saveAndFlush(d);
        String note = (previous == null ? "Courier cost recorded: " : "Courier cost changed from " + previous
                + " to ") + amount + " LKR" + (blank(r.reason()) ? "" : ". Reason: " + r.reason().trim());
        event(d, DeliveryEvent.Type.COST_RECORDED, d.getStatus(), d.getStatus(), null, note, now);
        audit.record("DELIVERY_COURIER_COST", "ORDER", o.orderId(),
                Map.of("reference", o.reference(), "changed", previous != null));
        return detail(o, d);
    }

    private static final BigDecimal MAX_COST = new BigDecimal("999999.99");

    // ------------------------------------------------------------------ internals

    private DeliveryDetail finishMove(OrderSummary o, Delivery d, DeliveryStatus from, DeliveryStatus to,
            StatusRequest r, Instant at) {
        d.moveTo(to, at);
        String message = blank(r.customerMessage()) ? defaultMessage(to, d) : r.customerMessage().trim();
        d.latestUpdate(message, trim(r.internalNote()));
        deliveries.saveAndFlush(d);
        event(d, DeliveryEvent.Type.STATUS_CHANGED, from, to, message, trim(r.internalNote()), at);
        audit.record("DELIVERY_STATUS_CHANGED", "ORDER", o.orderId(),
                Map.of("reference", o.reference(), "from", from.name(), "to", to.name()));
        return detail(orders.requireByReference(o.reference()), d);
    }

    private Delivery ensure(OrderSummary o) {
        return deliveries.findByOrderId(o.orderId()).orElseGet(() -> {
            if (!ACTIVE_ORDER_STATUSES.contains(o.status())) {
                throw new BusinessRuleException("ORDER_NOT_DELIVERABLE",
                        "Delivery records can be created only for confirmed orders that are not closed.");
            }
            Delivery d = deliveries.saveAndFlush(new Delivery(o.orderId(), o.reference(), o.requestedDeliveryDate(),
                    o.confirmedDeliveryDate()));
            event(d, DeliveryEvent.Type.CREATED, null, d.getStatus(), null, "Delivery record created.", time.now());
            return d;
        });
    }

    private Delivery lockOrCreate(OrderSummary o, Long expectedVersion) {
        ensure(o);
        Delivery d = deliveries.lockByOrderReference(o.reference())
                .orElseThrow(() -> new ResourceNotFoundException("Delivery", o.reference()));
        if (expectedVersion != null && expectedVersion != d.getVersion()) {
            throw new ConflictException("STALE_DATA", "This delivery was changed by someone else. Reload and try"
                    + " again.");
        }
        return d;
    }

    private static void requireOpen(OrderSummary o, Delivery d) {
        if (CLOSED_ORDER.contains(o.status())) {
            throw new BusinessRuleException("ORDER_CLOSED", "This order is " + o.status().toLowerCase(Locale.ROOT)
                    + "; only closing its delivery record is allowed.");
        }
        if (DeliveryStatus.TERMINAL.contains(d.getStatus())) {
            throw new BusinessRuleException("DELIVERY_CLOSED", "This delivery is already "
                    + d.getStatus().label().toLowerCase(Locale.ROOT) + ".");
        }
    }

    private OrderSummary deliveryOrder(String reference) {
        OrderSummary o = orders.requireByReference(reference == null ? "" : reference.trim().toUpperCase(Locale.ROOT));
        if (o.deliveryAreaId() == null) {
            throw new BusinessRuleException("NO_DELIVERY", "This order has no delivery destination.");
        }
        return o;
    }

    private void event(Delivery d, DeliveryEvent.Type type, DeliveryStatus from,
            DeliveryStatus to, String customerMessage, String internalNote, Instant at) {
        events.save(new DeliveryEvent(d.getId(), type, from, to, customerMessage,
                internalNote, AuditLogService.currentActor().userId(), at));
    }

    private DeliveryDetail detail(OrderSummary o, Delivery d) {
        List<EventView> history = d == null ? List.of() : events.findByDeliveryIdOrderByOccurredAtAscIdAsc(d.getId())
                .stream().map(e -> new EventView(e.getId(), e.getType().name(),
                        e.getFromStatus() == null ? null : e.getFromStatus().name(),
                        e.getToStatus() == null ? null : e.getToStatus().name(), e.getCustomerMessage(),
                        e.getInternalNote(), e.isCustomerVisible(), e.getOccurredAt()))
                .toList();
        List<String> allowed = d == null || CLOSED_ORDER.contains(o.status())
                ? (d != null && d.getHandedOverAt() == null && !DeliveryStatus.TERMINAL.contains(d.getStatus())
                        ? List.of("CANCELLED") : List.of())
                : Arrays.stream(DeliveryStatus.values())
                        .filter(s -> DeliveryStatus.mayMove(d.getStatus(), s, d.getHandedOverAt() != null))
                        .map(Enum::name).toList();
        return new DeliveryDetail(row(o, d), o.recipientPhone(), o.addressText(), o.deliveryCharge(),
                d == null ? null : d.getCourierCost(), d == null ? null : d.getCourierCostRecordedAt(),
                Money.CURRENCY, d == null ? null : d.getCustomerMessage(), d == null ? null : d.getInternalNote(),
                allowed, history);
    }

    static DeliveryRow row(OrderSummary o, Delivery d) {
        DeliveryStatus status = effectiveStatus(o, d);
        return new DeliveryRow(o.reference(), o.orderType(), o.status(), o.recipientName(), o.deliveryAreaName(),
                o.district(), o.requestedDeliveryDate(),
                d != null && d.getConfirmedDate() != null ? d.getConfirmedDate() : o.confirmedDeliveryDate(),
                status.name(), status.label(), d != null, d == null ? null : d.getCourierId(),
                d == null ? null : d.getCourierName(), d == null ? null : d.getTrackingReference(),
                d == null ? null : d.getHandedOverAt(), d != null && d.getCourierCost() != null,
                d == null ? null : d.getVersion());
    }

    /** Without a record: SCHEDULED when the order has a confirmed date, else PENDING. Cancelled orders: CANCELLED. */
    static DeliveryStatus effectiveStatus(OrderSummary o, Delivery d) {
        if (d == null) {
            if (CLOSED_ORDER.contains(o.status())) {
                return DeliveryStatus.CANCELLED;
            }
            return o.confirmedDeliveryDate() == null ? DeliveryStatus.PENDING : DeliveryStatus.SCHEDULED;
        }
        if (CLOSED_ORDER.contains(o.status()) && d.getHandedOverAt() == null
                && !DeliveryStatus.TERMINAL.contains(d.getStatus())) {
            return DeliveryStatus.CANCELLED;
        }
        return d.getStatus();
    }

    private static LocalDate date(DeliveryRow r) {
        return r.confirmedDate() != null ? r.confirmedDate() : r.requestedDate();
    }

    private static List<Long> variantIds(OrderSummary o) {
        return o.lines().stream().map(OrderLine::variantId).filter(Objects::nonNull).distinct().toList();
    }

    private static String defaultMessage(DeliveryStatus to, Delivery d) {
        return switch (to) {
            case SCHEDULED -> "Delivery scheduled.";
            case HANDED_TO_COURIER -> "Parcel handed to " + d.getCourierName() + ".";
            case IN_TRANSIT -> "Your parcel is on the way.";
            case OUT_FOR_DELIVERY -> "Your parcel is out for delivery.";
            case DELAYED -> "Your delivery is delayed. We will update you soon.";
            case FAILED_ATTEMPT -> "The courier could not deliver the parcel. We will arrange another attempt.";
            case DELIVERED -> "Delivered.";
            case RETURNED -> "The parcel was returned to the shop. We will contact you.";
            case CANCELLED -> "Delivery cancelled.";
            case PENDING -> null;
        };
    }

    private static DeliveryStatus parse(String value) {
        try {
            return DeliveryStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Unknown delivery status.");
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String trim(String s) {
        return blank(s) ? null : s.trim();
    }

    /** For the cost provider and reports: courier costs keyed by order id. */
    @Transactional(readOnly = true)
    public Map<Long, Delivery> recordsFor(List<Long> orderIds) {
        Map<Long, Delivery> map = new HashMap<>();
        if (!orderIds.isEmpty()) {
            deliveries.findByOrderIdIn(orderIds).forEach(d -> map.put(d.getOrderId(), d));
        }
        return map;
    }
}
