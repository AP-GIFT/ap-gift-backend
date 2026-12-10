package com.apgift.delivery.calendar;

/**
 * Availability of one business date. The order of the constants is the order of precedence when a date breaks more
 * than one rule (a Sunday inside the lead-time window is reported as SUNDAY, as in Figma C07).
 */
public enum DayStatus {
    AVAILABLE("Available"),
    PAST("Date has passed"),
    ORDER_DATE("Today: same-day delivery is not available"),
    SUNDAY("Sunday: no deliveries"), // only when Sunday deliveries are off
    SATURDAY_CLOSED("Saturday deliveries are turned off"),
    PUBLIC_HOLIDAY("Public holiday: no deliveries"), // only when public-holiday deliveries are off
    BLOCKED("Blocked by the shop"),
    LEAD_TIME("Within the minimum preparation time"),
    BEYOND_HORIZON("Too far ahead to book");

    private final String label;

    DayStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Calendar closures (independent of lead time): Sundays, closed Saturdays, holidays and blocked dates. */
    public boolean isClosure() {
        return this == SUNDAY || this == SATURDAY_CLOSED || this == PUBLIC_HOLIDAY || this == BLOCKED;
    }
}
