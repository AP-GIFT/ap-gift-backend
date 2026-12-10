package com.apgift.delivery.record;

import com.apgift.finance.api.CourierCostProvider;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Module 7 contract: the actual courier cost the owner recorded on the order's delivery record. */
@Component
public class DeliveryCourierCostProvider implements CourierCostProvider {

    private final DeliveryRepository deliveries;

    public DeliveryCourierCostProvider(DeliveryRepository deliveries) {
        this.deliveries = deliveries;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CourierCost> actualCourierCost(long orderId) {
        return deliveries.findByOrderId(orderId).filter(d -> d.getCourierCost() != null)
                .map(DeliveryCourierCostProvider::cost);
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Map<Long, CourierCost> actualCourierCosts(java.util.Collection<Long> orderIds) {
        java.util.Map<Long, CourierCost> result = new java.util.HashMap<>();
        if (orderIds == null || orderIds.isEmpty()) {
            return result;
        }
        deliveries.findByOrderIdIn(orderIds).stream().filter(d -> d.getCourierCost() != null)
                .forEach(d -> result.put(d.getOrderId(), cost(d)));
        return result;
    }

    private static CourierCost cost(com.apgift.delivery.record.Delivery d) {
        return new CourierCost(d.getCourierCost(), d.getCourierName(), "Delivery record " + d.getOrderReference()
                + (d.getCourierName() == null ? "" : " (" + d.getCourierName() + ")"));
    }
}
