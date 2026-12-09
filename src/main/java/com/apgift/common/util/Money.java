package com.apgift.common.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money rules: always BigDecimal in Java and numeric(12,2) in PostgreSQL, currency LKR.
 * Never use double or float for money. An unknown price is null, never zero.
 */
public final class Money {

    public static final String CURRENCY = "LKR";
    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private Money() {
    }

    /** Normalises an amount to two decimal places. Returns null for null. */
    public static BigDecimal of(BigDecimal amount) {
        return amount == null ? null : amount.setScale(SCALE, ROUNDING);
    }

    public static BigDecimal of(String amount) {
        return amount == null ? null : of(new BigDecimal(amount));
    }
}
