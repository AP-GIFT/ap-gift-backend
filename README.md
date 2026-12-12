# AP Gift and Teddy Bears | Backend

The Spring Boot REST API for the AP Gift and Teddy Bears storefront and owner dashboard. It serves the [React frontend](https://github.com/AP-GIFT/ap-gift-frontend) from a single application backed by PostgreSQL. The project was built for IS3200 Digital Business Management.

The API supports customer accounts, product browsing, gift personalization, checkout, custom quotations, and tracking. The protected owner API covers fulfillment, inventory and purchasing, outsourced jobs, finance, delivery, reporting, and store settings. Monetary values are in LKR and business dates use `Asia/Colombo`.

## Run locally

You need JDK 21 and a local PostgreSQL server. The repository includes the Maven Wrapper. Set `JAVA_HOME` to your JDK if you have multiple Java versions and check with `.\mvnw.cmd -v` (`./mvnw -v` on macOS or Linux). Start with a dedicated development database.

1. In `psql` or pgAdmin, run the following as a local PostgreSQL administrator. Replace the sample password with one for your machine.

   ```sql
   CREATE ROLE apgift_dev WITH LOGIN PASSWORD 'choose-a-local-password';
   CREATE DATABASE ap_gift OWNER apgift_dev;
   ```

2. From the backend repository root, copy the environment template and generate a signing secret in PowerShell.

   ```powershell
   Copy-Item .env.example .env
   $jwtBytes = New-Object byte[] 48
   [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($jwtBytes)
   [Convert]::ToBase64String($jwtBytes)
   ```

   On macOS or Linux, use `cp .env.example .env` and `openssl rand -base64 48`.

3. Edit the ignored `.env` file. Replace the active Neon example values with these local settings and remove the `DB_DIRECT_URL` line for local development.

   | Variable | Value or purpose |
   | --- | --- |
   | `DB_URL` | `jdbc:postgresql://localhost:5432/ap_gift` |
   | `DB_USERNAME` | `apgift_dev` |
   | `DB_PASSWORD` | Your local PostgreSQL password |
   | `JWT_SECRET` | The generated signing secret. The API requires at least 32 bytes. |
   | `CORS_ALLOWED_ORIGINS` | Defaults to `http://localhost:5173`. Update if the frontend origin changes. |
   | `FRONTEND_BASE_URL` | Defaults to `http://localhost:5173`. Used in links back to the storefront. |

   Spring imports `.env` from the repository root. Environment variables supplied by the shell or hosting platform override it. For an authorized Neon environment, use its pooled JDBC URL in `DB_URL`, its direct JDBC URL in `DB_DIRECT_URL` for Flyway, and `sslmode=require` in both URLs. Put credentials in `DB_USERNAME` and `DB_PASSWORD`.

4. Start the API from the repository root. Flyway applies migrations on startup.

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

   On macOS or Linux run `./mvnw spring-boot:run`.

   - [Health check](http://localhost:8080/api/v1/health)
   - [Swagger UI](http://localhost:8080/swagger-ui/index.html) and [OpenAPI JSON](http://localhost:8080/v3/api-docs) in the default `dev` profile

### Owner sign-in and sample data

To create the first owner on a fresh local database, set `OWNER_EMAIL`, `OWNER_PASSWORD`, `OWNER_FULL_NAME`, and `OWNER_PHONE` in `.env` before starting the API. Use a Sri Lankan phone number and a password with 8–72 characters, including a letter and a digit. Bootstrap runs only while no owner exists. Remove `OWNER_PASSWORD` from `.env` after the account is created, then use the frontend's `/owner/login` route to sign in.

Set `DEMO_SEED=true` on a disposable local database to load example products, photos, stock, and delivery settings. The seeder needs an owner account. Turn the flag off after seeding. For asset details, see [docs/ASSETS.md](docs/ASSETS.md).

Phone verification codes and password reset links appear in the server log in the default `dev` profile. SMS and email delivery require provider integration. Uploaded files are stored in the database by default. Set `APP_STORAGE_TYPE=local` to store new uploads under `APP_STORAGE_DIR`.

### Stripe Checkout sandbox

Cash on delivery and bank transfer are available through the regular checkout flow. Card checkout is an opt-in Stripe sandbox feature. With a disposable local database and a Stripe sandbox, run the Stripe CLI in a separate terminal:

```text
stripe login
stripe listen --events checkout.session.completed,checkout.session.expired --forward-to localhost:8080/api/v1/webhooks/stripe
```

In the backend's ignored `.env`, set `STRIPE_ENABLED=true`, `STRIPE_SECRET_KEY` to the sandbox API key, and `STRIPE_WEBHOOK_SECRET` to the signing secret printed by the listener. Start both apps and select **Card payment (test)** at checkout. For a custom order, accept the quotation and continue to payment from the order details. Use a [Stripe test card](https://docs.stripe.com/testing) and verify the order's payment status after returning to the storefront. The API records payment after verification. The production profile rejects the sandbox flag.

## Tests

Run `.\mvnw.cmd test` (or `./mvnw test` on macOS or Linux) for the test suite. For PostgreSQL integration tests, provision a separate disposable local database and user, then set the following values in the test terminal:

```powershell
$env:TEST_DB_URL = 'jdbc:postgresql://localhost:5432/ap_gift_test'
$env:TEST_DB_USERNAME = 'apgift_test'
$env:TEST_DB_PASSWORD = '<your local test password>'
$env:DB_URL = $env:TEST_DB_URL
$env:DB_DIRECT_URL = $env:TEST_DB_URL
$env:DB_USERNAME = $env:TEST_DB_USERNAME
$env:DB_PASSWORD = $env:TEST_DB_PASSWORD
.\mvnw.cmd clean package
```

The `DB_*` overrides point the full application startup and Flyway smoke test at the same local test database. Set `JWT_SECRET` in the environment or local `.env` before running it. The backup and restore integration test also requires `CREATEDB` on the test role and the PostgreSQL tools `pg_dump` and `pg_restore`. Keep tests, fixtures, and restore operations on disposable local databases.

## API and code layout

The API uses `/api/v1`. Customer self-service endpoints use `/api/v1/me`, and owner endpoints use `/api/v1/admin`. Authenticated calls use a bearer access token, with refresh handled through an HttpOnly cookie. Use the running Swagger UI for the API on your checkout or consult the checked-in [OpenAPI snapshot](docs/openapi.json).

| Path | Purpose |
| --- | --- |
| [src/main/java/com/apgift/](src/main/java/com/apgift/) | Feature packages for accounts, catalog, personalization, orders, quotations, inventory, finance, and delivery |
| [src/main/java/com/apgift/common/](src/main/java/com/apgift/common/) | Shared errors, pagination, files, and other application services |
| [src/main/resources/db/migration/](src/main/resources/db/migration/) | Flyway migrations. Hibernate validates the schema. |
| [src/test/java/com/apgift/](src/test/java/com/apgift/) | Unit, web, and PostgreSQL integration tests |

Use `dev` as the integration branch and open changes through a pull request. See the [development conventions](docs/CONVENTIONS.md) for API formats, module boundaries, and migration naming.

## Hosting and backups

[Dockerfile](Dockerfile) and [render.yaml](render.yaml) provide deployment configuration. The `prod` profile disables Swagger and development fixtures and requires secure cookies and a configured frontend origin. Use platform environment variables for credentials and signing secrets.

Database backups use `pg_dump`. Configure `BACKUP_PG_DUMP_PATH` and `BACKUP_PG_RESTORE_PATH` if the PostgreSQL client tools are outside your PATH. Restore is disabled by default. Review the backup policy and storage settings in [.env.example](.env.example).
