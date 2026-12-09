/**
 * Module 3: Cart and Gift Personalization (Member 3, GitHub Issue #4).
 *
 * <p>Owns: carts, gift box composition, personalization drafts, special sourcing and bulk inquiry drafts, design versions and approval (not final order creation).
 *
 * <p>Package by feature: this module keeps its own entities, DTOs, controllers,
 * services, repositories, mappers and Flyway migrations. Other modules call it only
 * through its public service interfaces, never through its repositories or tables.
 *
 * <p>Implemented (2026-12-09): {@code cart} (guest cookie and customer carts, merge, items, gift boxes, special
 * requests, reference uploads), {@code bulk} (bulk purchase inquiries), {@code design} (versioned mug designs and
 * customer approval keyed by an order subject). Public contracts for other modules live in {@code api}
 * ({@link com.apgift.personalization.api.CartCheckoutService}, {@link com.apgift.personalization.api.CheckoutDraft})
 * and {@link com.apgift.personalization.design.DesignApprovalService#open}. See project-docs/INTEGRATION_CONTRACTS.md.
 */
package com.apgift.personalization;
