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

## 2. Environment variables

The application reads its database settings from environment variables. **Spring Boot does not read `.env` files on its own**; `.env.example` is only a template listing the variables.

| Variable | Example | Required |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/ap_gift` | No in dev (this is the default) |
| `DB_USERNAME` | `apgift_dev` | Yes |
| `DB_PASSWORD` | your local password | Yes |
| `SERVER_PORT` | `8080` | No |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | No |
| `SPRING_PROFILES_ACTIVE` | `dev` | No (dev is the default) |

Set them for the current PowerShell window:

```powershell
$env:DB_USERNAME = "apgift_dev"
$env:DB_PASSWORD = "your-local-password"
```

Or in IntelliJ IDEA: Run > Edit Configurations > `ApGiftApplication` > Environment variables.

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

## Security status

Foundation only: every endpoint except `GET /api/v1/health` (and Swagger in dev) returns `401`. Login, JWT, password hashing and the `CUSTOMER` and `OWNER` roles are added by Issue #2 (Accounts and Security).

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
