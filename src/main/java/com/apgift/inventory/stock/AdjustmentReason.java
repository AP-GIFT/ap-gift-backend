package com.apgift.inventory.stock;

import java.util.EnumSet;
import java.util.Set;

/** Reasons for a manual stock adjustment. */
public enum AdjustmentReason {
    OPENING_STOCK,
    COUNT_CORRECTION,
    FOUND,
    RETURNED_TO_STOCK,
    DAMAGED,
    LOST,
    INTERNAL_USE,
    EXPIRED,
    OTHER;

    private static final Set<AdjustmentReason> INCREASE = EnumSet.of(OPENING_STOCK, COUNT_CORRECTION, FOUND,
            RETURNED_TO_STOCK, OTHER);
    private static final Set<AdjustmentReason> DECREASE = EnumSet.of(COUNT_CORRECTION, DAMAGED, LOST, INTERNAL_USE,
            EXPIRED, OTHER);

    public boolean allows(int quantityChange) {
        return quantityChange > 0 ? INCREASE.contains(this) : DECREASE.contains(this);
    }
}
