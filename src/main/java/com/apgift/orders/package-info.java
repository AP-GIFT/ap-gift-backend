/**
 * Module 4: checkout and order management (Member 4, Issue #5). Exclusive owner of the main order lifecycle.
 *
 * <ul>
 *   <li>{@code order}: entities (orders, item snapshots, components, customizations, status history, internal notes,
 *       checkout idempotency records), repositories and {@code OrderLifecycleRules}.</li>
 *   <li>{@code service}: {@code CheckoutService} (single-transaction checkout), {@code OrderQueries},
 *       {@code OrderViewAssembler}, dashboard source.</li>
 *   <li>{@code api}: {@code OrderLifecycleService} (validated transitions, quotation confirmation, delivery events,
 *       cancellation) and {@code OrderQueryService} for Modules 5, 7 and 8.</li>
 *   <li>{@code web}: {@code /api/v1/orders}, {@code /api/v1/me/orders}, {@code /api/v1/admin/orders} and the
 *       order-linked payment routes.</li>
 * </ul>
 */
package com.apgift.orders;
