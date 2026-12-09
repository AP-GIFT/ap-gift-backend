package com.apgift.inventory.stock;

import com.apgift.catalog.integration.StockStatus;

/** The one place that turns quantities into a stock state. Available = on hand - reserved. */
public final class StockStatusRules {

    private StockStatusRules() {
    }

    public static StockStatus status(boolean tracked, int onHand, int reserved, int threshold) {
        if (!tracked) {
            return StockStatus.NOT_TRACKED;
        }
        int available = onHand - reserved;
        if (available <= 0) {
            return StockStatus.OUT_OF_STOCK;
        }
        return available <= threshold ? StockStatus.LOW_STOCK : StockStatus.IN_STOCK;
    }
}
