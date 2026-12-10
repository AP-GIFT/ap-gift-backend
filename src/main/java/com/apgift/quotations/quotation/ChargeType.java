package com.apgift.quotations.quotation;

/** Quotation charge lines shown to the customer in the price breakdown. */
public enum ChargeType {
    PACKAGING("Packaging"),
    CUSTOMIZATION("Customization"),
    OUTSOURCING("Outsourced service"),
    DELIVERY("Delivery"),
    OTHER("Other");

    private final String label;

    ChargeType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
