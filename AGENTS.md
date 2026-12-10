# AGENTS.md: ap-gift-backend

Instructions for AI coding assistants and contributors working in this repository.

## Project

AP Gift and Teddy Bears: one integrated system with a responsive customer shop and a protected owner dashboard, backed by one Spring Boot API and one PostgreSQL database. Single-owner gift shop in Sri Lanka. English only, LKR, Asia/Colombo time. University group project with eight members.

Sister repository: https://github.com/AP-GIFT/ap-gift-frontend

## Stack

Java 21, Spring Boot 4.1, Maven wrapper, Spring Web MVC, Data JPA, Security, Validation, Flyway, PostgreSQL, springdoc-openapi, JUnit 5 and Mockito. No microservices, no Hibernate auto schema updates, no preview dependencies.

## Layout

`com.apgift.{module}` package by feature (entities, DTOs, controllers, services, repositories, mappers, tests inside the module), shared code in `com.apgift.common` and `com.apgift.config`, Flyway migrations in `src/main/resources/db/migration`. Full conventions: [docs/CONVENTIONS.md](docs/CONVENTIONS.md).

## Module ownership (issue numbers are the same in both repositories)

| Member | Module | Folder / package | Issue |
|---|---|---|---|
| all | Shared foundation | shared folders | #1 |
| 1 | Accounts, Security and Platform (also owns shared foundation and settings) | accounts | #2 |
| 2 | Product Catalog and Owner Overview (not stock quantities) | catalog | #3 |
| 3 | Cart and Gift Personalization (not final order creation) | personalization | #4 |
| 4 | Checkout and Order Management (exclusive order lifecycle owner) | orders | #5 |
| 5 | Custom Quotations and Outsourced Jobs | quotations | #6 |
| 6 | Inventory, Purchases and Suppliers (exclusive stock owner) | inventory | #7 |
| 7 | Payments, Expenses and Order Costing (exclusive financial calculations) | finance | #8 |
| 8 | Delivery, Tracking and Reporting | delivery | #9 |

## Rules

- Work only inside the module you were asked to change. Do not modify another module's tables, entities or screens; call its public service interface (backend) or reuse shared components (frontend).
- Do not duplicate another module's logic (prices, stock, totals, statuses). Reports read authoritative data.
- Roles are only `CUSTOMER` and `OWNER`. Authorization is always enforced by the backend.
- Money is BigDecimal / numeric(12,2) and travels as a JSON string. Unknown prices are null, never zero.
- Keep order, payment, delivery and design approval statuses separate.
- Out of scope: payment gateways, courier APIs, GPS, Sinhala translation, mobile apps, microservices, supplier/courier portals, staff/payroll, loyalty, AI recommendations, social media automation.
- Never commit secrets, `.env` files, real customer data, receipts or bank details. Use `.env.example` for templates.
- Branch from `dev` as `feature/m{N}-...`, use Conventional Commits, open PRs into `dev`. Do not push, merge or close issues unless asked.
- Visual reference: Figma file `Z9Ea73eeOAayBbHZPAbCmX` (read-only).
- Ask before deciding pending business questions: phone verification, password recovery, JWT refresh strategy, media storage, inventory costing method, stock issue stage, delivery areas and charges, refund policy, hosting, data retention.

## Commands

`./mvnw test` (or `mvnw.cmd test` on Windows; set `TEST_DB_URL`/`TEST_DB_USERNAME`/`TEST_DB_PASSWORD` for a local, disposable test database to run the integration tests; never point them at Neon), `./mvnw spring-boot:run` with the database variables and `JWT_SECRET` set

## Current scope

Issue #1 (shared foundation) is set up. Issue #2 (Module 1) is implemented in `com.apgift.accounts` plus shared utilities in `com.apgift.common`:

- Get the signed-in user only through `CurrentUser` (`id()`, `isOwner()`, `sessionId()`).
- Saved addresses for checkout/delivery: `CustomerAddressLookup` (returns a snapshot only when the address belongs to the customer).
- Uploads: `FileStorageService.store(file, UploadPolicy, userId)` with your own `UploadPolicy`; serve through `GET /api/v1/files/{id}`.
- Audit: `AuditLogService.record(action, targetType, targetId, details)`; never log secrets or full personal data.
- Rate limits: `RateLimiter`. Secure random values and hashes: `SecureTokens`.
- Delivery settings (Module 8) and payment settings (Module 7) are not part of the accounts settings tables.

Issue #3 (Module 2) is implemented in `com.apgift.catalog`:

- Products, variants and prices for other modules: `CatalogLookupService` (`requireSellableVariant`, `findVariant(s)`, `findProduct`). Copy prices into your own snapshots; never read catalog tables.
- Module 6 provides stock by implementing `catalog.integration.StockAvailabilityProvider` (one bean).
- Modules 3 to 8 feed the owner dashboard by implementing their interface in `catalog.dashboard.DashboardSources`.

Issue #7 (Module 6) is implemented in `com.apgift.inventory`:

- Stock quantities change only through `inventory.stock.StockLedger` (row locks, one stock movement per change, database checks on hand >= reserved >= 0).
- Module 4 reserves, releases and issues stock with `inventory.api.InventoryReservationService` inside its own transaction (only for confirmed orders; idempotent per reference; issue happens exactly once).
- Availability and summaries: `inventory.api.InventoryQueryService`. Acquisition costs for Module 7: `inventory.api.InventoryCostService` (moving weighted average). Module 4 calls `issue` when an order is dispatched or collected and `release` when it is cancelled before that.
- Module 7 shows supplier payment status in the purchase screens by implementing `inventory.integration.SupplierPaymentInfoProvider`; inventory never records payments.

Issue #9 Part A (Module 8 delivery eligibility and scheduling) is implemented in `com.apgift.delivery`:

- Validate delivery areas and dates only through `delivery.api.DeliveryValidationService`: `validateRequestedDate` (customer choice, full rules) and `validateConfirmedDate` (owner confirmation, no customer lead time). Call it again when saving; the frontend calendar is only guidance.
- Calendar helpers for other modules: `isDeliveryDay`, `earliestDeliveryDate`. Delivery charges come only from owner-configured areas (`DeliveryQuote.deliveryCharge`); never invent one.
- Part B is implemented: couriers (`delivery.courier`), one delivery record per order with its own status and event history (`delivery.record.DeliveryService`), secure order tracking (`delivery.tracking`), reports and CSV exports (`delivery.report`).
- Delivery status is separate from order status. Handing a parcel to the courier calls Module 4 `OrderLifecycleService.recordDeliveryEvent(DISPATCHED)`; delivery calls it with DELIVERED. Never change order status from delivery code any other way.
- Actual courier cost reaches Module 7 only through `finance.api.CourierCostProvider` (implemented by `DeliveryCourierCostProvider`).
- Reports read Module 4/6/7 public services (`OrderQueryService`, `InventoryQueryService`, `FinancialSummaryService`, `OrderCostingService`, `PaymentObligationService`); they never recalculate money or keep report tables. CSV text goes through `CsvWriter` (formula-injection safe).

## Permanent development workflow

Follow the workflow in the parent folder's AGENTS.md ("Permanent development workflow"). In short: inspect before building, keep to your module, work on the module branch synced with `dev`, never force/reset/delete branches, never commit, push, merge, close issues or deploy without the user's approval, run all tests, use only isolated test databases, never expose secrets, and update `DEVELOPMENT_PROGRESS.md` and the integration contracts after every task.
