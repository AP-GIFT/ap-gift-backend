# AP Gift development conventions

Shared by `ap-gift-frontend` and `ap-gift-backend`. Agreed during Issue #1 (shared foundation). Change only by team agreement.

## Architecture

- One Spring Boot application (modular monolith), one PostgreSQL database, one React + Vite frontend.
- Eight modules, the same names on both sides: `accounts`, `catalog`, `personalization`, `orders`, `quotations`, `inventory`, `finance`, `delivery`.
- A module owns its tables, entities, endpoints and screens. Other modules call it through its public Java service interface (for example `InventoryReservationService`), never through its repositories, tables or HTTP.
- Exclusive owners: order lifecycle = `orders`; stock quantities = `inventory`; authoritative money calculations = `finance`. Reports and dashboards read from those owners and never recalculate or duplicate their logic.

## REST API

- Prefix: `/api/v1`. Owner-only endpoints: `/api/v1/admin/...`. Customer self-service: `/api/v1/me/...`.
- Resources are plural nouns in kebab-case: `/api/v1/products`, `/api/v1/admin/service-providers`.
- JSON fields are camelCase. No response envelope: success returns the resource or a `PageResponse`.
- Status codes: `200` OK, `201` created (with `Location` header), `204` no content, `400` validation or malformed request, `401` not signed in, `403` not allowed, `404` not found, `409` conflict, duplicate or stale version, `422` business rule broken, `500` unexpected.
- Error body (every error):

```json
{
  "timestamp": "2026-12-09T08:30:00Z",
  "status": 400,
  "error": "Bad Request",
  "code": "VALIDATION_FAILED",
  "message": "Some fields are invalid.",
  "path": "/api/v1/...",
  "fieldErrors": [{ "field": "phone", "message": "must not be blank" }]
}
```

  `code` is a stable UPPER_SNAKE_CASE value the frontend can switch on. Modules throw `ApiException`, `ResourceNotFoundException`, `ConflictException` or `BusinessRuleException` with their own codes (for example `STOCK_UNAVAILABLE`).
- Validation: Bean Validation annotations on request DTOs (`@Valid @RequestBody`). Never trust the frontend; repeat every rule on the backend.
- Pagination: `?page=0&size=20&sort=createdAt,desc` (zero-based, max size 100), response `{ content, page, size, totalElements, totalPages }`.
- Repeated submissions (checkout, payments): send an `Idempotency-Key` header; the owning module decides how it is stored.
- Entities are never returned directly; use request and response DTOs (Java records).

## Money, dates and identifiers

- Money: `BigDecimal` in Java, `numeric(12,2)` in PostgreSQL, currency LKR. JSON sends money as a **string** (`"1250.00"`) so it stays exact. Never use float or double. An unknown price is `null`, never `0`.
- Business dates (delivery dates, report ranges, "today") use `Asia/Colombo` through `BusinessTime`. Timestamps are stored as `timestamptz` (UTC) and sent as ISO 8601. Dates without time are `YYYY-MM-DD`.
- Primary keys: `bigint generated always as identity`, column `id`. Foreign keys: `{referenced_table_singular}_id`.
- Customer-facing references are separate from ids, for example an order reference such as `APG-261209-0001` (exact format decided by the orders module). Never expose sequential ids where a customer could guess another customer's record.
- Keep order, payment, delivery and design approval statuses in separate columns. Status values are UPPER_SNAKE_CASE strings.

## Database and Flyway

- Hibernate never changes the schema (`ddl-auto: validate`). All changes are Flyway migrations in `src/main/resources/db/migration`.
- File name: `V{yyyyMMddHHmm}__{module}_{description}.sql`, for example `V202612151030__catalog_create_categories.sql`. The timestamp avoids version clashes between members.
- Never edit a migration that is already merged into `dev`; add a new one.
- Tables and columns are snake_case; table names plural (`products`, `stock_movements`).
- Constraint names: `pk_{table}`, `fk_{table}_{column}`, `uq_{table}_{column}`, `ck_{table}_{rule}`, `ix_{table}_{column}`.
- Audit columns (via `AuditableEntity`): `created_at`, `updated_at`, `created_by`, `updated_by`, `version`. Business history (status changes, stock and payment changes) is kept in the owning module's history tables.
- Multi-step business operations (confirm order and reserve stock) run in one `@Transactional` service method.

## Frontend

- Feature folders under `src/features/{module}`; shared UI in `src/components/ui`; design tokens only in `src/styles/tokens.css` (no hard-coded hex colours in components).
- All HTTP calls go through `src/services/api.js`. Errors arrive in the same shape as the backend error body.
- Route guards only hide screens; the backend enforces access.
- Use the Figma file as the visual reference; ask for the relevant frame when starting a screen.

## Git workflow

- Integration branch: `dev`. `main` is for releases only.
- Branch per member and task from `dev`: `feature/m{N}-{short-name}` (for example `feature/m6-inventory-purchasing`); shared work uses `feature/project-foundation`.
- Commit messages: Conventional Commits, for example `feat(catalog): add product list endpoint`, `fix(orders): ...`, `docs: ...`, `chore: ...`.
- Open a pull request into `dev`, reference the issue (`Closes #5`), make sure lint, build and tests pass, and ask another member to review. Do not push directly to `dev` or `main`.
- Never commit secrets, real customer data, receipts, bank details or `.env` files.
