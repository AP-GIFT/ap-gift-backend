package com.apgift.finance.payment;

/** Ledger entry kind. PAYMENT adds to the amount paid; REFUND (recorded manually from Part B) subtracts. */
public enum TransactionKind {
    PAYMENT,
    REFUND
}
