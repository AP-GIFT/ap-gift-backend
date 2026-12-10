package com.apgift.finance.api;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Contract for Module 8 Part B (couriers and delivery records): the actual courier cost of one order once the owner has
 * recorded it. Module 8 provides one bean. Without it (or while no cost is recorded) order costing shows the courier
 * cost as NOT_RECORDED and the actual profit as incomplete; Module 7 never invents a courier cost.
 */
public interface CourierCostProvider {

    Optional<CourierCost> actualCourierCost(long orderId);

    /** @param source short label of where the figure was recorded, for example "Delivery record D-123" */
    record CourierCost(BigDecimal amount, String courierName, String source) {
    }
}
