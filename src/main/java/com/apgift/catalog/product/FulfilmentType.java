package com.apgift.catalog.product;

/**
 * Product information about how the item is supplied. STOCKED items get their availability from
 * Module 6 (inventory); MADE_TO_ORDER items are prepared per order and have no stock count.
 */
public enum FulfilmentType {
    STOCKED,
    MADE_TO_ORDER
}
