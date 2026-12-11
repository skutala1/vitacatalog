# catalog-service

The source of truth for products, variants/SKUs, the attribute registry, localized content, shipping restrictions and lifecycle states.

- **Planned stack:** Java 21, Spring Boot (current stable), PostgreSQL with JSONB attributes, Flyway, OpenAPI, Testcontainers
- **Built in:** Lab 1

## Build

Requires JDK 21. Maven comes from the wrapper (ADR 0002); don't use a system `mvn`.

```sh
./mvnw verify          # Windows: mvnw.cmd verify
```

Tests run against a real PostgreSQL 18 started by Testcontainers, so Docker must be running.

## Run locally

```sh
docker compose -f infra/compose.yaml up -d                 # from the repo root
./mvnw spring-boot:run -Dspring-boot.run.profiles=local    # from this directory
```

The `local` profile connects to `localhost:5432` with throwaway local credentials.
Override them with `CATALOG_DB_PORT` and `CATALOG_DB_PASSWORD` (compose reads the same variables).

## Database

- Flyway owns the schema: `src/main/resources/db/migration`. Migrations are append-only once applied.
- Persistence uses Spring Data JPA with guardrails (ADR 0004): `ddl-auto=validate`, no open session in view, no cross-aggregate associations or cascades.
- Check, unique and foreign-key constraints back up the service's validation. `SchemaMigrationTests` covers them.

## API code generation

The HTTP contract is `src/main/resources/openapi/catalog-api.yaml` (spec-first, ADR 0003).
`openapi-generator-maven-plugin` generates the server interfaces (`dev.vitacatalog.catalog.api`) and
models (`dev.vitacatalog.catalog.api.model`) into `target/generated-sources/openapi` on every build.
Controllers implement the generated interfaces. To change the API, change the spec first.

The API is served under the spec's server URL, `/api/v1` (for example `GET /api/v1/product-types`).
Errors are RFC 9457 problem details (`application/problem+json`) whose messages never echo submitted values.
Writes to existing resources need the last `ETag` in `If-Match` (428 if missing, 412 if stale).
