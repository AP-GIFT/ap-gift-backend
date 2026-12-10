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
                .map(d -> new CourierCost(d.getCourierCost(), d.getCourierName(),
                        "Delivery record " + d.getOrderReference()
                                + (d.getCourierName() == null ? "" : " (" + d.getCourierName() + ")")));
    }
}
