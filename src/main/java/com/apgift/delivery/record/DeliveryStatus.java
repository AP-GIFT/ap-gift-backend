package com.apgift.delivery.record;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Delivery status owned by Module 8. It is separate from the main order status (Module 4): only HANDED_TO_COURIER
 * (order DISPATCHED) and DELIVERED (order COMPLETED) are sent to Module 4 as delivery events.
 */
public enum DeliveryStatus {
    PENDING("Not Scheduled"),
    SCHEDULED("Scheduled"),
    HANDED_TO_COURIER("Handed to Courier"),
    IN_TRANSIT("In Transit"),
    OUT_FOR_DELIVERY("Out for Delivery"),
    DELAYED("Delayed"),
    FAILED_ATTEMPT("Delivery Attempt Failed"),
    DELIVERED("Delivered"),
    RETURNED("Returned to Shop"),
    CANCELLED("Cancelled");

    public static final Set<DeliveryStatus> TERMINAL = EnumSet.of(DELIVERED, CANCELLED);
    public static final Set<DeliveryStatus> ISSUES = EnumSet.of(DELAYED, FAILED_ATTEMPT, RETURNED);
    /** With the courier (the order has left the shop). */
    public static final Set<DeliveryStatus> WITH_COURIER = EnumSet.of(HANDED_TO_COURIER, IN_TRANSIT,
            OUT_FOR_DELIVERY);

    private static final Map<DeliveryStatus, Set<DeliveryStatus>> BEFORE_HANDOFF = Map.of(
            PENDING, EnumSet.of(SCHEDULED, CANCELLED),
            SCHEDULED, EnumSet.of(HANDED_TO_COURIER, DELAYED, CANCELLED),
            DELAYED, EnumSet.of(SCHEDULED, HANDED_TO_COURIER, CANCELLED));

    private static final Set<DeliveryStatus> ON_THE_WAY = EnumSet.of(IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERED,
            DELAYED, FAILED_ATTEMPT, RETURNED);

    private static final Map<DeliveryStatus, Set<DeliveryStatus>> AFTER_HANDOFF = Map.of(
            HANDED_TO_COURIER, ON_THE_WAY,
            IN_TRANSIT, EnumSet.of(OUT_FOR_DELIVERY, DELIVERED, DELAYED, FAILED_ATTEMPT, RETURNED),
            OUT_FOR_DELIVERY, EnumSet.of(DELIVERED, DELAYED, FAILED_ATTEMPT, RETURNED),
            DELAYED, EnumSet.of(IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERED, FAILED_ATTEMPT, RETURNED),
            FAILED_ATTEMPT, EnumSet.of(OUT_FOR_DELIVERY, DELIVERED, DELAYED, RETURNED),
            RETURNED, EnumSet.of(HANDED_TO_COURIER));

    private final String label;

    DeliveryStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Manual status moves. handedOver: the parcel has already been given to a courier at least once. */
    public static boolean mayMove(DeliveryStatus from, DeliveryStatus to, boolean handedOver) {
        if (from == to) {
            return false;
        }
        Map<DeliveryStatus, Set<DeliveryStatus>> rules = handedOver ? AFTER_HANDOFF : BEFORE_HANDOFF;
        return rules.getOrDefault(from, Set.of()).contains(to);
    }
}
