package com.apgift.orders.order;

import java.util.EnumSet;
import java.util.Set;

/**
 * Main order lifecycle owned by Module 4. Payment, delivery and design approval statuses are kept by their own
 * modules and never stored here.
 *
 * <p>Standard: CONFIRMED, PREPARING, READY_FOR_DISPATCH, DISPATCHED, COMPLETED. Custom: SUBMITTED, UNDER_REVIEW,
 * AWAITING_CUSTOMER_ACCEPTANCE, then the standard path from CONFIRMED. CANCELLED and DECLINED close an order.
 */
public enum OrderStatus {
    SUBMITTED("Submitted"),
    UNDER_REVIEW("Under Review"),
    AWAITING_CUSTOMER_ACCEPTANCE("Awaiting Customer Acceptance"),
    CONFIRMED("Confirmed"),
    PREPARING("Preparing"),
    READY_FOR_DISPATCH("Ready for Dispatch"),
    DISPATCHED("Dispatched"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled"),
    DECLINED("Declined");

    /** Before confirmation: no stock reserved and no payment obligation. */
    public static final Set<OrderStatus> UNCONFIRMED = EnumSet.of(SUBMITTED, UNDER_REVIEW,
            AWAITING_CUSTOMER_ACCEPTANCE);
    /** Stock has left the shop (issued through Module 6). */
    public static final Set<OrderStatus> LEFT_SHOP = EnumSet.of(DISPATCHED, COMPLETED);
    public static final Set<OrderStatus> CLOSED = EnumSet.of(COMPLETED, CANCELLED, DECLINED);

    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean isConfirmedStage() {
        return !UNCONFIRMED.contains(this) && this != CANCELLED && this != DECLINED;
    }
}
