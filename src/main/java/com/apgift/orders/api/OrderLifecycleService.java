package com.apgift.orders.api;

import com.apgift.common.exception.ApiException;
import com.apgift.common.exception.BusinessRuleException;
import com.apgift.common.exception.ConflictException;
import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.common.util.BusinessTime;
import com.apgift.delivery.api.DeliveryContracts.DeliveryCheck;
import com.apgift.delivery.api.DeliveryValidationService;
import com.apgift.finance.api.PaymentContracts.ObligationRequest;
import com.apgift.finance.api.PaymentMethod;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.inventory.api.InventoryReservationService;
import com.apgift.inventory.api.InventoryReservationService.ReservationResult;
import com.apgift.inventory.api.InventoryReservationService.StockLine;
import com.apgift.orders.api.OrderContracts.AcceptedQuotation;
import com.apgift.orders.api.OrderContracts.DeliveryEvent;
import com.apgift.orders.order.ActorType;
import com.apgift.orders.order.CustomerOrder;
import com.apgift.orders.order.OrderItem;
import com.apgift.orders.order.OrderLifecycleRules;
import com.apgift.orders.order.OrderNote;
import com.apgift.orders.order.OrderNoteRepository;
import com.apgift.orders.order.OrderRepository;
import com.apgift.orders.order.OrderStatus;
import com.apgift.orders.order.OrderStatusHistory;
import com.apgift.orders.order.OrderStatusHistoryRepository;
import com.apgift.orders.order.OrderType;
import com.apgift.personalization.design.DesignApprovalService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only way to change an order's lifecycle status (Module 4 is its exclusive owner). Owner endpoints, Module 5
 * (quotations) and Module 8 (delivery events) all go through these validated transitions. Each change locks the
 * order row, writes one status history row and runs the side effects of the owning modules in the same transaction:
 * stock reserve/issue/release (Module 6), payment obligation create/cancel (Module 7) and design closure (Module 3).
 */
@Service
public class OrderLifecycleService {

    static final String STOCK_REF = "ORDER";

    private final OrderRepository orders;
    private final OrderStatusHistoryRepository history;
    private final OrderNoteRepository notes;
    private final InventoryReservationService inventory;
    private final PaymentObligationService obligations;
    private final DesignApprovalService designs;
    private final DeliveryValidationService delivery;
    private final BusinessTime time;
    private final com.apgift.common.audit.AuditLogService audit;

    public OrderLifecycleService(OrderRepository orders, OrderStatusHistoryRepository history,
            OrderNoteRepository notes, InventoryReservationService inventory, PaymentObligationService obligations,
            DesignApprovalService designs, DeliveryValidationService delivery, BusinessTime time,
            com.apgift.common.audit.AuditLogService audit) {
        this.orders = orders;
        this.history = history;
        this.notes = notes;
        this.inventory = inventory;
        this.obligations = obligations;
        this.designs = designs;
        this.delivery = delivery;
        this.time = time;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ owner (A04)

    /** Owner status change. Quotation-driven statuses are refused here; they belong to Module 5's flow. */
    @Transactional
    public CustomerOrder ownerTransition(String reference, String target, String note, Long expectedVersion,
            long ownerId) {
        OrderStatus to = parse(target);
        CustomerOrder o = lock(reference, expectedVersion);
        if (to == OrderStatus.CANCELLED) {
            throw new BusinessRuleException("USE_CANCEL_ACTION", "Use the cancel action to cancel an order.");
        }
        if (to == OrderStatus.AWAITING_CUSTOMER_ACCEPTANCE || to == OrderStatus.CONFIRMED
                && o.getOrderType() == OrderType.CUSTOM) {
            throw new BusinessRuleException("QUOTATION_FLOW_REQUIRED",
                    "Custom requests move to this status only through the quotation and customer acceptance.");
        }
        if (!OrderLifecycleRules.ownerMayMove(o.getOrderType(), o.getStatus(), to)) {
            throw notAllowed(o.getStatus(), to);
        }
        if (to == OrderStatus.DECLINED) {
            if (note == null || note.isBlank()) {
                throw new BusinessRuleException("REASON_REQUIRED", "Enter a reason for declining this request.");
            }
            close(o, OrderStatus.DECLINED, note.trim(), ActorType.OWNER, ownerId);
            return o;
        }
        apply(o, to, note, ActorType.OWNER, ownerId);
        return o;
    }

    /** Cancels an order before it leaves the shop: releases stock, cancels the payment obligation and designs. */
    @Transactional
    public CustomerOrder cancel(String reference, String reason, Long expectedVersion, ActorType actor,
            Long actorId) {
        CustomerOrder o = lock(reference, expectedVersion);
        if (!OrderLifecycleRules.mayCancel(o.getStatus())) {
            throw new BusinessRuleException("ORDER_NOT_CANCELLABLE", o.getStatus() == OrderStatus.DISPATCHED
                    ? "This order has already left the shop and can no longer be cancelled."
                    : "This order is already " + o.getStatus().label().toLowerCase() + ".");
        }
        close(o, OrderStatus.CANCELLED, reason == null ? null : reason.trim(), actor, actorId);
        return o;
    }

    @Transactional
    public OrderNote addNote(String reference, String note, long ownerId) {
        CustomerOrder o = orders.findByReference(reference)
                .orElseThrow(() -> new ResourceNotFoundException("Order", reference));
        return notes.save(new OrderNote(o.getId(), note.trim(), ownerId, time.now()));
    }

    // ------------------------------------------------------------------ Module 5 (quotations)

    /** Owner sent a quotation: SUBMITTED or UNDER_REVIEW to AWAITING_CUSTOMER_ACCEPTANCE. Idempotent. */
    @Transactional
    public void markQuotationSent(String reference, String quotationReference) {
        CustomerOrder o = lock(reference, null);
        if (o.getStatus() == OrderStatus.AWAITING_CUSTOMER_ACCEPTANCE) {
            return;
        }
        quotationMove(o, OrderStatus.AWAITING_CUSTOMER_ACCEPTANCE,
                "Quotation " + (quotationReference == null ? "" : quotationReference + " ")
                        + "sent. Waiting for your acceptance.");
    }

    /** The customer asked for quotation changes: back to UNDER_REVIEW. Idempotent. */
    @Transactional
    public void markQuotationChangesRequested(String reference, String note) {
        CustomerOrder o = lock(reference, null);
        if (o.getStatus() == OrderStatus.UNDER_REVIEW) {
            return;
        }
        quotationMove(o, OrderStatus.UNDER_REVIEW, note == null ? "Quotation changes requested." : note);
    }

    /**
     * The customer accepted the final quotation: validates the confirmed delivery date (Module 8), reserves stock
     * (Module 6), creates the CUSTOM payment obligation (Module 7) and confirms the order. Idempotent for the same
     * quotation reference.
     */
    @Transactional
    public CustomerOrder confirmAcceptedQuotation(AcceptedQuotation accepted) {
        CustomerOrder o = lock(accepted.orderReference(), null);
        if (o.getOrderType() != OrderType.CUSTOM) {
            throw new BusinessRuleException("NOT_A_CUSTOM_REQUEST", "Only custom requests are confirmed by quotation.");
        }
        if (o.getStatus().isConfirmedStage() && accepted.quotationReference() != null
                && accepted.quotationReference().equals(o.getQuotationReference())) {
            return o;
        }
        if (!OrderLifecycleRules.quotationMayMove(o.getOrderType(), o.getStatus(), OrderStatus.CONFIRMED)) {
            throw notAllowed(o.getStatus(), OrderStatus.CONFIRMED);
        }
        BigDecimal total = accepted.acceptedTotal();
        if (total == null || total.signum() <= 0) {
            throw new BusinessRuleException("INVALID_TOTAL", "The accepted total must be greater than zero.");
        }
        // Module 5 passes the accepted quotation's lines (substitutions included); otherwise the order's own items
        List<StockLine> lines = accepted.stockLines() != null ? List.copyOf(accepted.stockLines()) : stockLines(o);
        List<Long> variantIds = lines.stream().map(StockLine::variantId).distinct().toList();
        var quote = delivery.validateConfirmedDate(new DeliveryCheck(o.getDeliveryAreaId(),
                o.getDeliveryAreaId() == null ? o.getDistrict() : null,
                o.getDeliveryAreaId() == null ? o.getCity() : null, accepted.confirmedDeliveryDate(), variantIds,
                List.of(), accepted.extraPreparationDays()));
        if (total.stripTrailingZeros().scale() > 2) {
            throw new BusinessRuleException("AMOUNT_PRECISION", "Amounts can have at most 2 decimal places.");
        }
        total = total.setScale(2);
        Instant now = time.now();
        OrderStatus from = o.getStatus();
        o.confirm(now, quote.date(), total, accepted.quotationReference());
        reserve(o, lines);
        history.save(new OrderStatusHistory(o.getId(), from, OrderStatus.CONFIRMED,
                "Quotation accepted. Order confirmed for delivery on " + quote.date() + ".", true, ActorType.CUSTOMER,
                o.getCustomerId(), now));
        obligations.createForConfirmedOrder(new ObligationRequest(o.getId(), o.getReference(), o.getCustomerId(),
                com.apgift.finance.api.OrderType.CUSTOM, PaymentMethod.valueOf(o.getPaymentMethod()), total, true,
                "order:" + o.getId() + ":confirm"));
        orders.saveAndFlush(o);
        return o;
    }

    /** The customer declined the quotation (or it expired): DECLINED. Idempotent. */
    @Transactional
    public void declineQuotation(String reference, String reason) {
        CustomerOrder o = lock(reference, null);
        if (o.getStatus() == OrderStatus.DECLINED) {
            return;
        }
        if (!OrderLifecycleRules.quotationMayMove(o.getOrderType(), o.getStatus(), OrderStatus.DECLINED)) {
            throw notAllowed(o.getStatus(), OrderStatus.DECLINED);
        }
        close(o, OrderStatus.DECLINED, reason == null ? "Quotation declined." : reason, ActorType.CUSTOMER,
                o.getCustomerId());
    }

    // ------------------------------------------------------------------ Module 8 (delivery events)

    /** DISPATCHED: from READY_FOR_DISPATCH (issues stock). DELIVERED: to COMPLETED. Repeats are ignored. */
    @Transactional
    public CustomerOrder recordDeliveryEvent(String reference, DeliveryEvent event, String note) {
        CustomerOrder o = lock(reference, null);
        OrderStatus to = event == DeliveryEvent.DISPATCHED ? OrderStatus.DISPATCHED : OrderStatus.COMPLETED;
        if (o.getStatus() == to || event == DeliveryEvent.DISPATCHED && o.getStatus() == OrderStatus.COMPLETED) {
            return o;
        }
        if (!OrderLifecycleRules.ownerMayMove(o.getOrderType(), o.getStatus(), to)) {
            throw notAllowed(o.getStatus(), to);
        }
        apply(o, to, note, ActorType.SYSTEM, null);
        return o;
    }

    /** Generic validated transition for internal callers (same rules as the owner endpoint). */
    @Transactional
    public CustomerOrder transition(String reference, OrderStatus to, String note) {
        CustomerOrder o = lock(reference, null);
        if (!OrderLifecycleRules.ownerMayMove(o.getOrderType(), o.getStatus(), to) || to == OrderStatus.DECLINED) {
            throw notAllowed(o.getStatus(), to);
        }
        apply(o, to, note, ActorType.SYSTEM, null);
        return o;
    }

    // ------------------------------------------------------------------ internals

    private void apply(CustomerOrder o, OrderStatus to, String note, ActorType actor, Long actorId) {
        if (to == OrderStatus.READY_FOR_DISPATCH || OrderStatus.LEFT_SHOP.contains(to)) {
            requireApprovedDesigns(o);
        }
        if (OrderStatus.LEFT_SHOP.contains(to) && !OrderStatus.LEFT_SHOP.contains(o.getStatus())
                && PaymentMethod.STRIPE.name().equals(o.getPaymentMethod())) {
            obligations.requireStripePaidForDispatch(o.getId());
        }
        Instant now = time.now();
        OrderStatus from = o.getStatus();
        if (OrderStatus.LEFT_SHOP.contains(to) && o.isStockReserved() && !o.isStockIssued()) {
            // stock is issued once, when the order leaves the shop (dispatch or customer collection)
            inventory.issue(STOCK_REF, o.getReference());
            o.markStockIssued();
        }
        o.moveTo(to, now);
        orders.saveAndFlush(o);
        String text = note == null || note.isBlank() ? defaultNote(from, to) : note.trim();
        history.save(new OrderStatusHistory(o.getId(), from, to, text, true, actor, actorId, now));
        audit.record("ORDER_STATUS_CHANGED", "ORDER", o.getId(),
                Map.of("reference", o.getReference(), "from", from.name(), "to", to.name()));
    }

    private void close(CustomerOrder o, OrderStatus closed, String reason, ActorType actor, Long actorId) {
        Instant now = time.now();
        OrderStatus from = o.getStatus();
        if (o.getConfirmedAt() != null) {
            // Module 7 refuses (409 PAYMENT_ALREADY_RECORDED) once money was recorded: the whole cancel rolls back
            obligations.cancelForOrder(o.getId(), reason);
        }
        int released = o.isStockReserved() && !o.isStockIssued()
                ? inventory.release(STOCK_REF, o.getReference(), "Order " + o.getReference() + " "
                        + closed.label().toLowerCase())
                : 0;
        for (OrderItem item : o.getItems()) {
            if (item.isDesignRequired()) {
                designs.cancel(DesignApprovalService.SUBJECT_ORDER_ITEM, item.getItemReference());
            }
        }
        o.close(closed, now, reason);
        orders.saveAndFlush(o);
        history.save(new OrderStatusHistory(o.getId(), from, closed,
                reason == null || reason.isBlank() ? closed.label() : reason, true, actor, actorId, now));
        if (released > 0) {
            history.save(new OrderStatusHistory(o.getId(), closed, closed, "Reserved stock released.", false,
                    ActorType.SYSTEM, null, now));
        }
        audit.record("ORDER_" + closed.name(), "ORDER", o.getId(), Map.of("reference", o.getReference()));
    }

    private void quotationMove(CustomerOrder o, OrderStatus to, String note) {
        if (!OrderLifecycleRules.quotationMayMove(o.getOrderType(), o.getStatus(), to)) {
            throw notAllowed(o.getStatus(), to);
        }
        Instant now = time.now();
        OrderStatus from = o.getStatus();
        o.moveTo(to, now);
        orders.saveAndFlush(o);
        history.save(new OrderStatusHistory(o.getId(), from, to, note, true, ActorType.SYSTEM, null, now));
    }

    private void reserve(CustomerOrder o, List<StockLine> lines) {
        if (lines.isEmpty()) {
            o.markStockReserved(false);
            return;
        }
        ReservationResult result = inventory.reserve(STOCK_REF, o.getReference(), lines);
        o.markStockReserved(result.lines().stream().anyMatch(l -> l.tracked()));
    }

    /** Catalog variants of the order (products and gift box components). Special items have no stock. */
    static List<StockLine> stockLines(CustomerOrder o) {
        List<StockLine> lines = new ArrayList<>();
        for (OrderItem item : o.getItems()) {
            if (item.getVariantId() != null) {
                lines.add(new StockLine(item.getVariantId(), item.getQuantity()));
            }
            item.getComponents().stream().filter(c -> c.getVariantId() != null)
                    .forEach(c -> lines.add(new StockLine(c.getVariantId(), c.getQuantity() * item.getQuantity())));
        }
        return lines;
    }

    private void requireApprovedDesigns(CustomerOrder o) {
        for (OrderItem item : o.getItems()) {
            if (item.isDesignRequired()
                    && !designs.isApproved(DesignApprovalService.SUBJECT_ORDER_ITEM, item.getItemReference())) {
                throw new BusinessRuleException("DESIGN_APPROVAL_PENDING",
                        "The customer has not approved the design for " + item.getTitle() + " yet.");
            }
        }
    }

    private CustomerOrder lock(String reference, Long expectedVersion) {
        CustomerOrder o = orders.lockByReference(reference)
                .orElseThrow(() -> new ResourceNotFoundException("Order", reference));
        if (expectedVersion != null && expectedVersion != o.getVersion()) {
            throw new ConflictException("STALE_DATA", "This order was changed by someone else. Reload and try again.");
        }
        return o;
    }

    private static OrderStatus parse(String value) {
        try {
            return OrderStatus.valueOf(value.trim().toUpperCase());
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Unknown order status.");
        }
    }

    private static BusinessRuleException notAllowed(OrderStatus from, OrderStatus to) {
        return new BusinessRuleException("TRANSITION_NOT_ALLOWED",
                "An order cannot move from " + from.label() + " to " + to.label() + ".");
    }

    private static String defaultNote(OrderStatus from, OrderStatus to) {
        return switch (to) {
            case UNDER_REVIEW -> "AP Gift is reviewing your request.";
            case PREPARING -> "Your gift is being prepared.";
            case READY_FOR_DISPATCH -> "Your gift is packed and ready for dispatch.";
            case DISPATCHED -> "Your gift has left the shop.";
            case COMPLETED -> from == OrderStatus.READY_FOR_DISPATCH ? "Collected by the customer." : "Delivered.";
            default -> to.label();
        };
    }
}
