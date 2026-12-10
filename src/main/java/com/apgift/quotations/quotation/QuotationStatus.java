package com.apgift.quotations.quotation;

/**
 * Stored quotation status. A version is editable only as DRAFT; once SENT its items, charges and terms are frozen
 * (also enforced by database triggers). "Expired" is derived from {@code validUntil} and never stored, so an expired
 * version stays SENT until the owner sends a revision or the order is closed.
 */
public enum QuotationStatus {
    DRAFT,
    SENT,
    ACCEPTED,
    DECLINED,
    CHANGES_REQUESTED,
    /** A newer version was sent; this one can no longer be accepted. */
    SUPERSEDED,
    /** Closed without a customer decision (order declined or cancelled before a decision). */
    WITHDRAWN
}
