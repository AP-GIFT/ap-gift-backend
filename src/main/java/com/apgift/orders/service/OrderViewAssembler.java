package com.apgift.orders.service;

import com.apgift.common.files.FileStorageService;
import com.apgift.finance.api.PaymentContracts.PaymentSummary;
import com.apgift.finance.api.PaymentObligationService;
import com.apgift.finance.api.PaymentProofService;
import com.apgift.inventory.api.InventoryReservationService;
import com.apgift.orders.order.CustomerOrder;
import com.apgift.orders.order.OrderItem;
import com.apgift.orders.order.OrderLifecycleRules;
import com.apgift.orders.order.OrderNoteRepository;
import com.apgift.orders.order.OrderStatus;
import com.apgift.orders.order.OrderStatusHistory;
import com.apgift.orders.order.OrderStatusHistoryRepository;
import com.apgift.orders.web.OrderDtos.ComponentView;
import com.apgift.orders.web.OrderDtos.ContactView;
import com.apgift.orders.web.OrderDtos.CustomizationView;
import com.apgift.orders.web.OrderDtos.DeliveryView;
import com.apgift.orders.web.OrderDtos.DesignLink;
import com.apgift.orders.web.OrderDtos.ItemView;
import com.apgift.orders.web.OrderDtos.NoteView;
import com.apgift.orders.web.OrderDtos.OrderListItem;
import com.apgift.orders.web.OrderDtos.OrderView;
import com.apgift.orders.web.OrderDtos.OwnerOrderView;
import com.apgift.orders.web.OrderDtos.OwnerPanel;
import com.apgift.orders.web.OrderDtos.RecipientView;
import com.apgift.orders.web.OrderDtos.ReservedLineView;
import com.apgift.orders.web.OrderDtos.StageView;
import com.apgift.orders.web.OrderDtos.TimelineEntry;
import com.apgift.personalization.design.DesignApprovalService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Builds customer-safe and owner views. Payment and design states come from their owning modules. */
@Component
public class OrderViewAssembler {

    static final String STOCK_REFERENCE_TYPE = "ORDER";

    private final OrderStatusHistoryRepository history;
    private final OrderNoteRepository notes;
    private final PaymentObligationService payments;
    private final PaymentProofService proofs;
    private final DesignApprovalService designs;
    private final InventoryReservationService reservations;

    public OrderViewAssembler(OrderStatusHistoryRepository history, OrderNoteRepository notes,
            PaymentObligationService payments, PaymentProofService proofs, DesignApprovalService designs,
            InventoryReservationService reservations) {
        this.history = history;
        this.notes = notes;
        this.payments = payments;
        this.proofs = proofs;
        this.designs = designs;
        this.reservations = reservations;
    }

    public OrderView customerView(CustomerOrder o) {
        return view(o, false);
    }

    public OwnerOrderView ownerView(CustomerOrder o) {
        OrderView view = view(o, true);
        boolean canCancel = OrderLifecycleRules.mayCancel(o.getStatus());
        List<String> transitions = OrderLifecycleRules.ownerTargets(o.getOrderType(), o.getStatus()).stream()
                .map(Enum::name).toList();
        List<ReservedLineView> reserved = o.isStockReserved()
                ? reservations.reservationsOf(STOCK_REFERENCE_TYPE, o.getReference()).stream()
                        .map(r -> new ReservedLineView(r.variantId(), r.quantity(), r.tracked())).toList()
                : List.of();
        List<NoteView> noteViews = notes.findByOrderIdOrderByCreatedAtDescIdDesc(o.getId()).stream()
                .map(n -> new NoteView(n.getId(), n.getNote(), n.getCreatedAt())).toList();
        return new OwnerOrderView(view, new OwnerPanel(o.getCustomerId(), transitions, canCancel, o.getVersion(),
                o.isStockReserved(), o.isStockIssued(), reserved,
                o.getConfirmedAt() == null ? List.of() : proofs.listForOwner(o.getId()), noteViews, null,
                null, null));
    }

    private OrderView view(CustomerOrder o, boolean owner) {
        List<TimelineEntry> timeline = history.findByOrderIdOrderByCreatedAtAscIdAsc(o.getId()).stream()
                .filter(h -> owner || h.isCustomerVisible()).map(h -> timeline(h, owner)).toList();
        PaymentSummary payment = payments.summaryForOrder(o.getId(), o.getReference());
        return new OrderView(o.getReference(), o.getOrderType().name(), o.getStatus().name(),
                o.getStatus().label(), o.getCheckoutId(), o.getPlacedAt(), o.getConfirmedAt(), o.getClosedAt(),
                o.getClosedReason(), new ContactView(o.getCustomerName(), o.getCustomerPhone(),
                        o.getCustomerEmail()),
                new RecipientView(o.isRecipientIsCustomer(), o.getRecipientName(), o.getRecipientPhone(),
                        o.getGiftMessage()),
                delivery(o), o.getPaymentMethod(), o.getItemsSubtotal(), o.getKnownItemsSubtotal(),
                o.getDeliveryCharge(), o.getTotal(), o.getCurrency(), o.isQuotationRequired(),
                o.getQuotationReference(), o.isDesignApprovalRequired(), o.getItems().stream().map(this::item)
                        .toList(),
                progress(o, timeline), timeline, payment, designLinks(o));
    }

    private static TimelineEntry timeline(OrderStatusHistory h, boolean owner) {
        return new TimelineEntry(h.getFromStatus() == null ? null : h.getFromStatus().name(), h.getToStatus().name(),
                h.getToStatus().label(), h.getNote(), owner ? h.getActorType().name() : null, h.getCreatedAt());
    }

    static DeliveryView delivery(CustomerOrder o) {
        boolean confirmed = o.getConfirmedDeliveryDate() != null;
        return new DeliveryView(o.getAddressLine1(), o.getAddressLine2(), o.getCity(), o.getDistrict(),
                o.getPostalCode(), o.getDeliveryInstructions(), o.getDeliveryAreaId(), o.getDeliveryAreaName(),
                o.getDeliveryCharge(), o.getRequestedDeliveryDate(), o.getConfirmedDeliveryDate(),
                confirmed ? o.getConfirmedDeliveryDate() : o.getRequestedDeliveryDate(),
                confirmed ? "CONFIRMED" : "REQUESTED");
    }

    private ItemView item(OrderItem i) {
        List<CustomizationView> customization = i.getCustomizations().stream()
                .map(c -> new CustomizationView(c.getFieldKey(), c.getLabel(), c.getFieldType(), c.getValue(),
                        c.getFileId() == null ? null : FileStorageService.urlOf(c.getFileId()), c.getFileName()))
                .toList();
        List<ComponentView> components = i.getComponents().stream()
                .map(c -> new ComponentView(c.getComponentType(), c.getProductId(), c.getVariantId(), c.getName(),
                        c.getVariantLabel(), c.getQuantity(), c.getUnitPrice(), c.getLineTotal(), c.getDetails()))
                .toList();
        List<String> pending = i.getPendingCharges() == null || i.getPendingCharges().isBlank() ? List.of()
                : Arrays.asList(i.getPendingCharges().split("\n"));
        return new ItemView(i.getItemReference(), i.getLineNumber(), i.getItemType().name(), i.getProductId(),
                i.getVariantId(), i.getSku(), i.getTitle(), i.getProductName(), i.getVariantLabel(), i.getSize(),
                i.getColor(), i.getImageUrl(), i.getPricingMode(), i.getQuantity(), i.getUnitPrice(),
                i.getLineTotal(), pending, i.getDetails(), i.isDesignRequired(), customization, components);
    }

    private List<DesignLink> designLinks(CustomerOrder o) {
        List<DesignLink> links = new ArrayList<>();
        for (OrderItem i : o.getItems()) {
            if (!i.isDesignRequired()) {
                continue;
            }
            designs.findBySubject(DesignApprovalService.SUBJECT_ORDER_ITEM, i.getItemReference())
                    .ifPresent(d -> links.add(new DesignLink(i.getItemReference(), i.getTitle(), d.id(), d.status(),
                            d.currentVersion(), d.approvedVersion())));
        }
        return links;
    }

    private static List<StageView> progress(CustomerOrder o, List<TimelineEntry> timeline) {
        List<OrderStatus> path = OrderLifecycleRules.path(o.getOrderType());
        int currentIndex = path.indexOf(o.getStatus());
        if (currentIndex < 0) {
            // cancelled or declined: stages reached before closing stay marked
            for (TimelineEntry t : timeline) {
                int idx = path.indexOf(OrderStatus.valueOf(t.status()));
                currentIndex = Math.max(currentIndex, idx);
            }
        }
        List<StageView> stages = new ArrayList<>();
        for (int i = 0; i < path.size(); i++) {
            stages.add(new StageView(path.get(i).name(), path.get(i).label(), i <= currentIndex,
                    path.get(i) == o.getStatus()));
        }
        return stages;
    }

    /** Rows for My Orders and A03. Payment statuses are loaded in one batch from Module 7. */
    public List<OrderListItem> listItems(Collection<CustomerOrder> orders) {
        Map<Long, PaymentSummary> pay = payments.summariesForOrders(orders.stream().map(CustomerOrder::getId)
                .toList());
        return orders.stream().map(o -> listItem(o, pay.get(o.getId()))).toList();
    }

    private static OrderListItem listItem(CustomerOrder o, PaymentSummary payment) {
        List<OrderItem> items = o.getItems();
        String summary = itemSummary(items);
        String image = items.stream().map(OrderItem::getImageUrl).filter(u -> u != null && !u.isBlank()).findFirst()
                .orElse(null);
        DeliveryView d = delivery(o);
        String paymentStatus = payment != null ? payment.status().name() : "NOT_DUE";
        return new OrderListItem(o.getReference(), o.getOrderType().name(), o.getStatus().name(),
                o.getStatus().label(), o.getPlacedAt(), o.getCustomerName(), summary, image,
                items.stream().mapToInt(OrderItem::getQuantity).sum(), o.getTotal(), o.getKnownItemsSubtotal(),
                o.isQuotationRequired() && o.getTotal() == null, d.date(), d.dateKind(), paymentStatus,
                o.getPaymentMethod(), o.isDesignApprovalRequired());
    }

    static String itemSummary(List<OrderItem> items) {
        if (items.isEmpty()) {
            return "";
        }
        String first = items.get(0).getTitle();
        return items.size() == 1 ? first : first + " + " + (items.size() - 1) + " more";
    }
}
