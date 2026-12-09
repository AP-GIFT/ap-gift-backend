package com.apgift.inventory.stock;

/** Kinds of stock movement. Every quantity change writes exactly one movement row. */
public enum MovementType {
    /** Accepted units from a purchase receipt (on hand +). */
    RECEIPT,
    ADJUSTMENT_IN,
    ADJUSTMENT_OUT,
    /** Confirmed order holds units (reserved +). */
    RESERVATION,
    /** Cancellation or change returns held units (reserved -). */
    RELEASE,
    /** Fulfilment takes reserved units out of stock (on hand - and reserved -). */
    ISSUE
}
