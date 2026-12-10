/**
 * Module 5: Custom Quotations and Outsourced Jobs (Member 5, GitHub Issue #6).
 *
 * <p>Owns: quotations, revisions, customer decisions, outsourced service jobs, service providers.
 *
 * <p>Package by feature: this module keeps its own entities, DTOs, controllers,
 * services, repositories, mappers and Flyway migrations. Other modules call it only
 * through its public service interfaces, never through its repositories or tables.
 *
 * <p>Public Java API for other modules: {@code com.apgift.quotations.api} (OutsourcedCostService for Module 7,
 * QuotationQueryService). Order status changes always go through Module 4's OrderLifecycleService.
 */
package com.apgift.quotations;
