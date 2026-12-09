package com.apgift.finance.api;

/**
 * Customer payment status, always separate from order, delivery and design statuses.
 *
 * <ul>
 *   <li>{@code NOT_DUE}: no obligation yet (custom order before quotation acceptance, or order not confirmed).</li>
 *   <li>{@code PENDING}: payment due, nothing verified or awaiting review.</li>
 *   <li>{@code AWAITING_VERIFICATION}: a bank receipt was submitted; it does NOT mean paid.</li>
 *   <li>{@code PARTIALLY_PAID}, {@code PAID}: from owner-verified payments only.</li>
 *   <li>{@code CANCELLED}: the order was cancelled before any payment was verified.</li>
 * </ul>
 */
public enum PaymentStatus {
    NOT_DUE,
    PENDING,
    AWAITING_VERIFICATION,
    PARTIALLY_PAID,
    PAID,
    CANCELLED
}
