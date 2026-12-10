/**
 * Module 8: Delivery, Tracking and Reporting (Member 8, GitHub Issue #9).
 *
 * <p>Owns: delivery settings and eligibility, courier records, delivery status, secure tracking, reports, CSV exports.
 *
 * <p>Part A (implemented): delivery settings, delivery areas and charges, working-day calendar (configurable
 * Saturdays, Sundays and public holidays; owner-blocked dates always closed), lead-time and preparation-time
 * rules, nearby-only cake delivery, the public availability calendar and the internal validation contract
 * {@link com.apgift.delivery.api.DeliveryValidationService} used by Modules 3, 4 and 5.
 *
 * <p>Part B (implemented): couriers, delivery records with their own status and event history (handoff and delivery
 * are reported to Module 4), actual courier cost for Module 7 ({@code DeliveryCourierCostProvider}), secure order
 * tracking (order reference + SMS code to the order's phone, short-lived token), owner reports that read Modules 4, 6
 * and 7, and formula-safe CSV exports.
 */
package com.apgift.delivery;
