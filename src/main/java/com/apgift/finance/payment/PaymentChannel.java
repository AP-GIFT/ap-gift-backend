package com.apgift.finance.payment;

/**
 * How a customer payment reached the shop. COURIER_REMITTANCE is Cash on Delivery collected by a courier and paid over
 * to the shop; the courier fee deducted from the remittance is kept as information (and as the fallback actual courier
 * cost when Module 8 has not recorded one).
 */
public enum PaymentChannel {
    DIRECT,
    COURIER_REMITTANCE
}
