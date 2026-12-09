package com.apgift.inventory.purchase;

/** Receiving state of a purchase. Supplier payment state is separate and owned by Module 7. */
public enum ReceivingStatus {
    PENDING_RECEIPT,
    PARTIALLY_RECEIVED,
    RECEIVED,
    CANCELLED
}
