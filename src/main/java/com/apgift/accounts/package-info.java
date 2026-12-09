/**
 * Module 1: Accounts, Security and Platform (Member 1, GitHub Issue #2).
 *
 * <p>Owns: authentication, authorization, customer accounts and addresses, business settings, policies, backups.
 *
 * <p>Package by feature: this module keeps its own entities, DTOs, controllers,
 * services, repositories, mappers and Flyway migrations. Other modules call it only
 * through its public service interfaces, never through its repositories or tables.
 *
 * <p>Implemented (Part 1.1): users table, registration, login, JWT, roles, owner provisioning
 * ({@code user}, {@code auth}, {@code security} packages). Public API for other modules:
 * {@link com.apgift.accounts.security.CurrentUser}.
 */
package com.apgift.accounts;
