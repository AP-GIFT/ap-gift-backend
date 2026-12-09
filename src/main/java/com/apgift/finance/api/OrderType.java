package com.apgift.finance.api;

/**
 * Order kind as seen by finance. CUSTOM orders (personalized, gift box, special request, quotation-priced) only get a
 * payment obligation after the customer accepts the owner's final quotation.
 */
public enum OrderType {
    STANDARD,
    CUSTOM
}
