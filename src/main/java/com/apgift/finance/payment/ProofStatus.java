package com.apgift.finance.payment;

/** Review state of an uploaded bank transfer receipt. SUBMITTED never means paid. */
public enum ProofStatus {
    SUBMITTED,
    VERIFIED,
    REJECTED
}
