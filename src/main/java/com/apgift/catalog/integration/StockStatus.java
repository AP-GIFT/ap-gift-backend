package com.apgift.catalog.integration;

/** Stock state of one variant as reported by Module 6 (inventory). */
public enum StockStatus {
    IN_STOCK,
    LOW_STOCK,
    OUT_OF_STOCK,
    /** Inventory does not track this variant (for example ribbon wrapping sold freely). */
    NOT_TRACKED
}
