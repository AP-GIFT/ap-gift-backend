package com.apgift.catalog.integration;

/**
 * Availability of one product variant, supplied by Module 6.
 *
 * @param status            current stock state
 * @param availableQuantity on hand minus reserved; null when not tracked. Shown to the owner only,
 *                          never in public catalog responses.
 */
public record StockAvailability(StockStatus status, Integer availableQuantity) {
}
