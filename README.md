# Enterprise Inventory Backend

Spring Boot Modular Monolith backend for the **Enterprise Inventory and Order Fulfillment Management System** (Version 1.0 — No Docker).

## Technology Stack

- **Java:** 25
- **Framework:** Spring Boot 4.1.3 (Web MVC, Data JPA, Security, Validation, Actuator)
- **Database:** PostgreSQL + Flyway (`ddl-auto=validate`)
- **API Docs:** OpenAPI / Swagger UI (`springdoc-openapi`)
- **Testing:** JUnit 5, Mockito, Spring Boot Test (`*Test` unit/slice, `*IT` PostgreSQL integration)

## Local Database Setup (PostgreSQL, No Docker)

1. Ensure PostgreSQL is installed and running locally on `localhost:5432`.
2. Initialize the non-superuser `inventory_app` role (with `NOBYPASSRLS`) and the dev/test databases:

```powershell
psql -U postgres -v app_password="'your_strong_local_password'" -f scripts/setup-postgres.sql
```

3. Create `.env` from `.env.example` and enter the same password for `DB_PASSWORD` and `TEST_DB_PASSWORD`:

```powershell
Copy-Item .env.example .env
```

## Running the Backend

```powershell
mvn spring-boot:run
```

Default endpoints when `local` profile is active:
- **Health check (API):** `http://localhost:8080/api/v1/health`
- **Actuator health:** `http://localhost:8080/actuator/health`
- **Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **OpenAPI JSON:** `http://localhost:8080/v3/api-docs`

## Running Tests

- **Unit and Web/Security slice tests (no DB required):**
  ```powershell
  mvn test
  ```
- **Full verification including PostgreSQL + Flyway integration tests (`*IT`):**
  ```powershell
  mvn verify
  ```

## Module Structure

Package boundaries under `com.company.inventory`:
`common`, `identity`, `tenant`, `organization`, `catalog`, `customer`, `supplier`, `procurement`, `inventory`, `costing`, `order`, `fulfillment`, `delivery`, `payment`, `returns`, `notification`, `reporting`, `audit`, `integration`, `background`.

