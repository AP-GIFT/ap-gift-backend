package com.apgift.finance.api;

/** Customer payment methods supported by AP Gift. */
public enum PaymentMethod {
    COD("Cash on Delivery", "Pay upon delivery."),
    BANK_TRANSFER("Bank Transfer",
            "Transfer after order creation. AP Gift manually verifies your receipt before the payment is accepted."),
    STRIPE("Card payment", "Pay securely with a test card on Stripe.");

    private final String displayName;
    private final String description;

    PaymentMethod(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String displayName() {
        return displayName;
    }

    public String description() {
        return description;
    }
}
