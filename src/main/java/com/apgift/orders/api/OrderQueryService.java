package com.apgift.orders.api;

import com.apgift.common.exception.ResourceNotFoundException;
import com.apgift.orders.api.OrderContracts.OrderLine;
import com.apgift.orders.api.OrderContracts.OrderSummary;
import com.apgift.orders.order.CustomerOrder;
import com.apgift.orders.order.OrderRepository;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only order data for Modules 5, 7 and 8. Never query the order tables directly. */
@Service
public class OrderQueryService {

    private final OrderRepository orders;

    public OrderQueryService(OrderRepository orders) {
        this.orders = orders;
    }

    @Transactional(readOnly = true)
    public Optional<OrderSummary> findByReference(String reference) {
        return orders.findByReference(reference).map(OrderQueryService::summary);
    }

    @Transactional(readOnly = true)
    public OrderSummary requireByReference(String reference) {
        return findByReference(reference).orElseThrow(() -> new ResourceNotFoundException("Order", reference));
    }

    /** For Module 7 (payment proofs and costing keyed by order id). */
    @Transactional(readOnly = true)
    public Optional<OrderSummary> findById(long orderId) {
        return orders.findById(orderId).map(OrderQueryService::summary);
    }

    /** Module 5 dashboard: custom requests the owner still has to review or quote (SUBMITTED or UNDER_REVIEW). */
    @Transactional(readOnly = true)
    public long countCustomRequestsAwaitingReview() {
        return orders.countByOrderTypeAndStatusIn(com.apgift.orders.order.OrderType.CUSTOM,
                java.util.List.of(com.apgift.orders.order.OrderStatus.SUBMITTED, com.apgift.orders.order.OrderStatus.UNDER_REVIEW));
    }

    /** True when the order belongs to the customer (customer-facing checks in other modules). */
    @Transactional(readOnly = true)
    public boolean isOwnedBy(String reference, long customerId) {
        return orders.findByReferenceAndCustomerId(reference, customerId).isPresent();
    }

    static OrderSummary summary(CustomerOrder o) {
        String address = Stream.of(o.getAddressLine1(), o.getAddressLine2(), o.getCity(), o.getDistrict())
                .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(", "));
        return new OrderSummary(o.getId(), o.getReference(), o.getOrderType().name(), o.getStatus().name(),
                o.getCustomerId(), o.getCustomerName(), o.getCustomerPhone(), o.getRecipientName(),
                o.getRecipientPhone(), address, o.getDistrict(), o.getDeliveryAreaId(), o.getDeliveryAreaName(),
                o.getDeliveryCharge(), o.getRequestedDeliveryDate(), o.getConfirmedDeliveryDate(),
                o.getPaymentMethod(), o.getItemsSubtotal(), o.getKnownItemsSubtotal(), o.getTotal(), o.getCurrency(),
                o.getQuotationReference(), o.getPlacedAt(), o.getConfirmedAt(),
                o.getItems().stream().map(i -> new OrderLine(i.getItemReference(), i.getItemType().name(),
                        i.getProductId(), i.getVariantId(), i.getTitle(), i.getQuantity(), i.getUnitPrice(),
                        i.getLineTotal(), i.isDesignRequired())).toList());
    }
}
