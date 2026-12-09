/**
 * Module 2: Product Catalog and Owner Overview (Member 2, GitHub Issue #3).
 *
 * <p>Owns: categories, products, variants, selling prices, product images, catalog search, owner dashboard summaries (not stock quantities).
 *
 * <p>Package by feature: this module keeps its own entities, DTOs, controllers,
 * services, repositories, mappers and Flyway migrations. Other modules call it only
 * through its public service interfaces, never through its repositories or tables.
 *
 * <p>Implemented (Issue #3): public catalog ({@code /api/v1/products}, {@code /api/v1/categories}), owner
 * administration ({@code /api/v1/admin/products}, {@code /api/v1/admin/categories}) and the owner dashboard
 * ({@code /api/v1/admin/dashboard}).
 *
 * <p>For other modules: {@link com.apgift.catalog.api.CatalogLookupService} (products, variants, current
 * prices, customization fields). Module 6 implements
 * {@link com.apgift.catalog.integration.StockAvailabilityProvider}; Modules 3 to 8 implement
 * {@link com.apgift.catalog.dashboard.DashboardSources} for their dashboard blocks.
 */
package com.apgift.catalog;
