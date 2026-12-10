package com.apgift.finance.payable;

/** How the shop paid money out (supplier, service provider or expense). Separate from customer payment methods. */
public enum PayoutMethod {
    CASH,
    BANK_TRANSFER,
    CHEQUE,
    CARD,
    OTHER
}
