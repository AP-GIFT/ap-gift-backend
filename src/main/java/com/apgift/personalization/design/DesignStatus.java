package com.apgift.personalization.design;

/** Status of a design request (kept separate from order, payment and delivery statuses). */
public enum DesignStatus {
    /** Waiting for the owner to upload the first design. */
    AWAITING_DESIGN,
    /** The current version waits for the customer's decision. */
    AWAITING_CUSTOMER,
    /** The customer asked for changes to the current version; the owner uploads a revision. */
    CHANGES_REQUESTED,
    /** The customer approved the current version; printing may start once the order is confirmed. */
    APPROVED,
    /** The order or item was cancelled; history is kept. */
    CANCELLED
}
