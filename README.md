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

## Tests

```powershell
.\mvnw.cmd test
```

Web-layer tests run without a database. `ApGiftApplicationTests` starts the whole application against PostgreSQL and runs the Flyway migrations; it is skipped unless `DB_URL` is set:

```powershell
$env:DB_URL = "jdbc:postgresql://localhost:5432/ap_gift"
.\mvnw.cmd test
```

## Security status (Issue #2, Part 1.1)

JWT bearer authentication for customers and the owner. Public: `GET /api/v1/health`, `POST /api/v1/auth/register` (always creates a `CUSTOMER`), `POST /api/v1/auth/login`, Swagger in dev. `GET /api/v1/me` needs a token; `/api/v1/admin/**` is `OWNER` only; everything else needs a token.

- Passwords: BCrypt (cost 12). Tokens: HS256, signed with `JWT_SECRET` (required, at least 32 bytes), issuer checked, lifetime `JWT_EXPIRATION` (default `60m`). No refresh token yet; logout means the frontend discards the token.
- Owner account: created once at start-up from `OWNER_EMAIL`, `OWNER_PASSWORD`, `OWNER_FULL_NAME`, `OWNER_PHONE` while no owner exists. Remove `OWNER_PASSWORD` from `.env` afterwards.
- Other modules get the signed-in user from `com.apgift.accounts.security.CurrentUser`, never from request data.

Auth integration tests (`AuthIntegrationTest`) need an isolated local database and are skipped otherwise; they refuse any non-localhost URL, so they never touch Neon:

```powershell
$env:TEST_DB_URL = "jdbc:postgresql://localhost:5432/ap_gift_test"
$env:TEST_DB_USERNAME = "apgift_test"
$env:TEST_DB_PASSWORD = "your-local-test-password"
.\mvnw.cmd test
```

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
