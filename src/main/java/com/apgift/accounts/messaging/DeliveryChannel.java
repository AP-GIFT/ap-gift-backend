package com.apgift.accounts.messaging;

/** How a verification code or reset link is delivered. */
public enum DeliveryChannel {
    /** No provider configured: the feature is unavailable. */
    NONE,
    /** Development/test only: written to the server log, never delivered to a person. */
    DEV_LOG,
    SMS,
    EMAIL
}
