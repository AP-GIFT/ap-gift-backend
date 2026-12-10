# ap-gift-backend

Spring Boot REST API for the AP Gift and Teddy Bears e-commerce website and owner dashboard (IS3200 Digital Business Management group project). The web client lives in [ap-gift-frontend](https://github.com/AP-GIFT/ap-gift-frontend).

## Tech stack

Java 21, Spring Boot 4.1, Maven (wrapper included, Maven 3.9), Spring Web MVC, Spring Data JPA (Hibernate), Spring Security, Bean Validation, Flyway, PostgreSQL, springdoc-openapi 3.1 (Swagger UI), JUnit 5, Mockito, Spring Boot Test.

One application structured as a modular monolith: `com.apgift.{accounts, catalog, personalization, orders, quotations, inventory, finance, delivery}` plus shared `config` and `common` packages.

## Requirements

- JDK 21 (`java -version` must show 21). Maven itself is not needed; use `mvnw.cmd`.
- PostgreSQL 14 or newer running locally (default port 5432).

## 1. Create the local database (once)

In `psql` (or pgAdmin) as an admin user:

```sql
CREATE USER apgift_dev WITH PASSWORD 'choose-a-local-password';
CREATE DATABASE ap_gift OWNER apgift_dev;
```

Flyway creates the tables automatically when the application starts.

## 2. Configure the database (`.env` file)

Copy `.env.example` to `.env` in the project root and fill in your values. `.env` is git-ignored, and the backend reads it automatically at start-up (`spring.config.import` in `application.yml`). Real environment variables, if set, take priority.

```powershell
Copy-Item .env.example .env
notepad .env
```

| Variable | Purpose |
|---|---|
| `DB_URL` | JDBC URL the app uses. For Neon, the **pooled** host (contains `-pooler`) with `?sslmode=require` |
| `DB_DIRECT_URL` | Optional. JDBC URL for Flyway migrations. For Neon, the **direct** host (no `-pooler`) |
| `DB_USERNAME` / `DB_PASSWORD` | Database user and password |
| `SERVER_PORT`, `CORS_ALLOWED_ORIGINS`, `DB_POOL_SIZE` | Optional, defaults 8080, `http://localhost:5173`, 5 |

Neon shows strings like `postgresql://USER:PASSWORD@HOST/DB?sslmode=require`. For JDBC write `jdbc:postgresql://HOST/DB?sslmode=require` and put the user and password in their own variables.

For a local PostgreSQL instead, see Option B in `.env.example` (create the database first with `CREATE DATABASE ap_gift;`).

## 3. Run (Windows PowerShell)

```powershell
cd ap-gift-backend
.\mvnw.cmd spring-boot:run
```

- Health check: http://localhost:8080/api/v1/health
- Swagger UI (dev profile only): http://localhost:8080/swagger-ui/index.html

On macOS or Linux use `./mvnw` instead of `.\mvnw.cmd`.

## Stripe Checkout sandbox

Point `DB_URL` at a disposable local PostgreSQL database. Clear `DB_DIRECT_URL` or set it to the same local
database so Flyway runs there as well. Set the matching local username and password. Run the Stripe CLI in another terminal:

```sh
stripe login
stripe listen --events checkout.session.completed,checkout.session.expired --forward-to localhost:8080/api/v1/webhooks/stripe
```

In the ignored backend `.env`, set `STRIPE_ENABLED=true`, `STRIPE_SECRET_KEY` to a key from the same
Stripe sandbox, and `STRIPE_WEBHOOK_SECRET` to the signing secret printed by `stripe listen`.
`FRONTEND_BASE_URL` must match the storefront origin (local default `http://localhost:5173`).
Start the backend and frontend, then select **Card payment** on checkout and continue from the order
confirmation. For custom orders with a card preference, accept the final quotation and pay from order details.
Use a [Stripe test card](https://docs.stripe.com/testing). Return to the order and confirm the payment status
changes after verification. Reopening checkout should resume its session while it is usable.

Checkout methods are advertised by `GET /api/v1/payment-methods`. The customer route
`POST /api/v1/orders/{reference}/stripe-checkout` creates or resumes a session for the customer's
own payable order. Use `?start=false` to reconcile an existing session without starting a new one.
Only a verified sandbox charge can write a Stripe payment to the finance ledger.

An open session expires after about one hour. To cancel an unpaid order sooner, expire the session in
Stripe first and let the expiration webhook reach the backend. To refund a verified sandbox payment,
complete the refund through Stripe, then record it in the owner payment ledger using the Stripe refund ID.
Use the resulting order and payment statuses to review cancellation. This sandbox flag is disabled by
default and startup rejects it under the production profile.

## Tests

```powershell
.\mvnw.cmd test
```

Web-layer tests run without a database. `ApGiftApplicationTests` starts the whole application against PostgreSQL and runs the Flyway migrations; it is skipped unless `DB_URL` is set:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/ap_gift"
$env:JWT_SECRET = "<a generated value of at least 32 bytes>"   # also read from .env
.\mvnw.cmd test
```

## Accounts, security and platform (Issue #2, Module 1)

### Required local configuration

`JWT_SECRET` is required. Without it (or when it is shorter than 32 bytes) start-up stops with
`JWT_SECRET must be set and at least 32 bytes long`. Generate a value and add it to `.env`:

```powershell
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
# then in .env:  JWT_SECRET=<paste the output on one line>
```

The `dev` profile (default) writes phone verification codes and password reset links to the
server log (`[DEV ONLY - NOT SENT]`) because no SMS or email provider is integrated yet. Any
other profile defaults to `none`, which reports those features as unavailable.

### Token and session strategy

- Access token: HS256 JWT, 15 minutes (`JWT_EXPIRATION`), returned in the JSON body. The frontend keeps it in memory only.
- Refresh token: 256-bit random value in an `HttpOnly`, `SameSite=Lax`, `Secure` (except the dev profile) cookie `apg_refresh`, path `/api/v1/auth`. Stored server-side only as a SHA-256 hash in `auth_sessions`. Rotated on every refresh; re-use of an old token after 30 s revokes the session. Idle timeout 14 days, absolute 30 days.
- Every access token carries the session id (`sid`) and is accepted only while that session is active and the account is `ACTIVE`, so logout, revocation, password reset and disabling take effect immediately.
- Refresh and logout need the `X-Requested-With` header and an allowed `Origin` (CSRF protection); CORS allows credentials for the configured origins only.
- Rate limits (in memory, per instance): sign-in per IP and per account (5 failures lock for 15 minutes), registration per IP, password recovery per IP and per account, password change failures, refresh per IP, verification code cool-down (60 s), 5 codes per hour, 10 per phone per day.

### Endpoints

| Method and path | Access | Purpose |
|---|---|---|
| `POST /api/v1/auth/register` | public | customer registration, signs in |
| `POST /api/v1/auth/login` | public | `{identifier, password}` (email or mobile); `{email, password}` still accepted |
| `POST /api/v1/auth/refresh` | refresh cookie | new access token, rotated cookie |
| `POST /api/v1/auth/logout` | refresh cookie | ends this session, clears the cookie |
| `GET /api/v1/auth/capabilities` | public | which verification and recovery channels are configured |
| `POST /api/v1/auth/password/forgot`, `/reset` | public | recovery by emailed one-time link (30 min) |
| `GET`, `PATCH /api/v1/me` | signed in | own profile; email or phone change needs the current password |
| `POST /api/v1/me/password` | signed in | change password; other sessions are signed out |
| `GET /api/v1/me/sessions`, `DELETE /me/sessions/{id}`, `POST /me/sessions/revoke-others` | signed in | session management |
| `GET`, `POST /api/v1/me/phone-verification`, `POST .../confirm` | signed in | 6-digit code, 10 minutes, 5 attempts |
| `/api/v1/me/addresses` (CRUD), `POST /me/addresses/{id}/default` | CUSTOMER | saved delivery addresses |
| `GET /api/v1/business` | public | business profile, published FAQ and policies |
| `GET`, `PUT /api/v1/admin/settings/business`, `POST`, `DELETE .../business/logo` | OWNER | business profile and logo |
| `/api/v1/admin/settings/policies` (CRUD) | OWNER | store policies and FAQ |
| `GET /api/v1/files/{id}` | by file visibility | authorized file download |
| `GET /api/v1/admin/audit-events` | OWNER | audit log |
| `GET /api/v1/admin/backups`, `/status`, `POST`, `GET /{ref}/download`, `POST /{ref}/restore` | OWNER | backups |

### Backups

Backups use `pg_dump` (custom format) into `BACKUP_DIR`. Install the PostgreSQL client tools
(same major version as the server or newer; Neon currently runs PostgreSQL 16/17) and set
`BACKUP_PG_DUMP_PATH` / `BACKUP_PG_RESTORE_PATH` if they are not on the PATH. A backup reads the
database and does not change it. Restore is disabled by default; it is only allowed for hosts in
`BACKUP_RESTORE_ALLOWED_HOSTS` (default localhost), needs the owner password and the typed phrase
`RESTORE <reference>`, checks the file checksum and schema version, takes a safety backup first,
and signs everyone out afterwards. Uploaded files are not included in database backups.

### Tests

Integration tests need an isolated local PostgreSQL database and are skipped otherwise; they
refuse any non-localhost URL, so they never touch Neon. The backup test creates and drops its own
disposable database, so the test user needs `CREATEDB`, and `pg_dump`/`pg_restore` must be on the PATH.

```powershell
$env:TEST_DB_URL = "jdbc:postgresql://localhost:5432/ap_gift_test"
$env:TEST_DB_USERNAME = "apgift_test"
$env:TEST_DB_PASSWORD = "your-local-test-password"
.\mvnw.cmd test
```

## Product catalog and owner dashboard (Issue #3, Module 2)

Package `com.apgift.catalog`, migration `V202612100900__catalog_create_catalog_tables.sql` (categories with the
shop's 10 default categories, products, product_occasions, product_variants, product_images, customization_field_defs).

- Public (no sign-in): `GET /api/v1/products` (search `q`, `category` slug, `minPrice`, `maxPrice`, repeated
  `sizes`/`colors`, `occasion`, `pricingMode`, `personalisable`, `giftBoxEligible`, `featured`, `sort` =
  featured|newest|price_asc|price_desc|name, `page`, `size` max 48), `GET /api/v1/products/{id or slug}`,
  `GET /api/v1/products/facets?category=`, `GET /api/v1/categories`. Only ACTIVE products in active categories.
- Owner: `GET/POST /api/v1/admin/products`, `GET /api/v1/admin/products/summary`, `GET/PATCH /api/v1/admin/products/{id}`
  (full update with `version`), `PATCH /api/v1/admin/products/{id}/status` (ACTIVE, INACTIVE, ARCHIVED),
  `POST /api/v1/admin/products/{id}/images`, `DELETE /api/v1/admin/products/{id}/images/{imageId}`,
  `PUT /api/v1/admin/products/{id}/images/order`, `GET/POST /api/v1/admin/categories`,
  `PATCH /api/v1/admin/categories/{id}`, `POST/DELETE /api/v1/admin/categories/{id}/image`,
  `GET /api/v1/admin/dashboard?from=YYYY-MM-DD&to=YYYY-MM-DD`.
- Products and variants are never deleted (archive / deactivate), so orders keep valid references.
- Quotation-required products have no prices (enforced by validation and a database check).
- No stock or cost columns: availability comes from Module 6 through `StockAvailabilityProvider`; until then it is
  `UNKNOWN`. Dashboard blocks from Modules 3 to 8 are `UNAVAILABLE` until they implement `DashboardSources`.
- Other modules use `com.apgift.catalog.api.CatalogLookupService` (variant snapshots with current prices).

## Uploaded files (images, payment slips, designs)
Uploaded file bytes are stored in the database (table `stored_file_contents`, `APP_STORAGE_TYPE=database`, the
default), so every backend that uses the same database (for example each team member's local backend on the shared
Neon database) shows the same product photos and uploads, with nothing to copy or commit. Files uploaded before this
were saved in the uploader's `APP_STORAGE_DIR` (`var/uploads`): the backend still reads them from there, and
copies them into the database at start-up (log line "Uploaded files: copied N ..."), so the person who uploaded them
only needs to start their backend once. `APP_STORAGE_TYPE=local` keeps bytes on local disk only.

## Demo data (optional, local demos only)
Set `DEMO_SEED=true` in `.env` and start the backend once. It adds 24 sample products (teddy bears from 30 cm
to a 120 cm giant, bunny, name/photo/couple mugs, rose and pastel bouquets, chocolate boxes, gift boxes, photo
frame and photo cushion, Christmas set, greeting card, candle set, wallet gift box, baby set, plus a quotation-only
custom cake and custom hamper) with prices in LKR, options, personalisation fields, four photos each
(`src/main/resources/demo/images`, see `docs/ASSETS.md`) and opening stock, plus 4 delivery areas and 2 blocked
dates. Everything goes through the normal catalog, upload, inventory and delivery services.
Running it again skips anything that already exists. Demo products from an older seed get the new photos, and
old demo products that are no longer in the list are archived. Then set `DEMO_SEED=false` (or delete the line).

`DEMO_SEED=remove` archives the demo products (found by their demo images), deactivates the demo areas and deletes
the demo blocked dates; past orders keep their history. The owner can also archive any product by hand.
The `prod` profile never loads the seeder and refuses to start while `DEMO_SEED` is set.

## Project structure

```text
src/main/java/com/apgift/
  ApGiftApplication.java
  config/      security, CORS, Jackson, JPA auditing, OpenAPI, clock, app properties
  common/      exception (global handler, ApiException types), response (error body, PageResponse),
               audit (AuditableEntity), util (Money, BusinessTime), web (ApiPaths), health
  accounts/ catalog/ personalization/ orders/ quotations/ inventory/ finance/ delivery/
src/main/resources/
  application.yml, application-dev.yml
  db/migration/   Flyway migrations (naming rule in docs/CONVENTIONS.md)
```

Team conventions: [docs/CONVENTIONS.md](docs/CONVENTIONS.md). Instructions for AI coding assistants: [AGENTS.md](AGENTS.md).

## Final integration (all eight modules, 2026-12-10)

All modules (accounts, catalog, cart/personalization, orders, quotations/outsourced jobs, inventory/purchasing,
finance, delivery/tracking/reports) are integrated in `dev`. Integration details live in `../project-docs/`
(`INTEGRATION_CONTRACTS.md`, `DEVELOPMENT_PROGRESS.md`, `DECISIONS.md`, `WINDOWS_SETUP.md`, `DEPLOYMENT.md`,
`DATABASE_MIGRATIONS.md`, `MANUAL_TEST_CHECKLIST.md`).

### API documentation

- Live Swagger UI (dev profile only): http://localhost:8080/swagger-ui/index.html
- Snapshot of the OpenAPI document: [`docs/openapi.json`](docs/openapi.json) (regenerate with the backend running:
  `curl http://localhost:8080/v3/api-docs -o docs/openapi.json`). Swagger and `/v3/api-docs` are disabled in `prod`.

### Full test suite on Windows (isolated local PostgreSQL only)

Integration tests run only when `TEST_DB_URL` points to `localhost`/`127.0.0.1`; they never touch Neon.

```powershell
# once, in psql as an admin user
#   CREATE USER apgift_test WITH PASSWORD 'apgift_test' CREATEDB;
#   CREATE DATABASE apgift_test OWNER apgift_test;
$env:TEST_DB_URL = "jdbc:postgresql://localhost:5432/apgift_test"
$env:TEST_DB_USERNAME = "apgift_test"
$env:TEST_DB_PASSWORD = "apgift_test"
$env:DB_URL = $env:TEST_DB_URL; $env:DB_USERNAME = "apgift_test"; $env:DB_PASSWORD = "apgift_test"
.\mvnw.cmd clean package          # compiles, runs all tests, builds target\ap-gift-backend-0.1.0-SNAPSHOT.jar
```

The surefire configuration in `pom.xml` keeps database connections under PostgreSQL's default `max_connections`
(100). `BackupRestoreIntegrationTest` needs `pg_dump`/`pg_restore` on the `PATH` (or `BACKUP_PG_DUMP_PATH`).
`StandardOrderSystemWorkflowIntegrationTest` runs one order through all eight modules over HTTP.

### Production profile

`SPRING_PROFILES_ACTIVE=prod` (set in the `Dockerfile` and `render.yaml`) uses `application-prod.yml`: Swagger off,
Secure cookies, no development fixtures, restore off, forwarded headers trusted only from the host's private proxy.
`ProductionSafetyCheck` stops start-up if the prod profile is combined with dev settings (dev profile, Swagger,
insecure cookies, `DELIVERY_DEV_FIXTURES=true`, `dev-log` messaging, a localhost or `*` CORS origin, a localhost
database, or a non-https `FRONTEND_BASE_URL`). Deployment files are prepared only: `Dockerfile`, `.dockerignore`,
`render.yaml`. Nothing has been deployed. See `../project-docs/DEPLOYMENT.md`.
