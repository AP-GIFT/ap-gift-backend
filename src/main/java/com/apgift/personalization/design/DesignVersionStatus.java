package com.apgift.personalization.design;

public enum DesignVersionStatus {
    AWAITING_CUSTOMER,
    CHANGES_REQUESTED,
    APPROVED,
    /** Replaced by a newer version (kept read-only with its feedback). */
    SUPERSEDED
}
