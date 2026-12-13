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

## Security scan (DAST)

`dast/` runs OWASP ZAP against a throwaway copy of the service with its own database, on a network without
internet access. GitHub runs it weekly and on demand (`.github/workflows/dast.yml`). To run it locally, from this directory:

```sh
./mvnw -DskipTests package
mkdir -p target/dast
docker compose -f dast/compose.yaml up --exit-code-from zap
docker compose -f dast/compose.yaml down -v
```

Reports are written to `target/dast/` (`report.html`, `coverage.md`). The scan fails on any finding of Low risk or
higher, and also when it didn't really test the API: `coverage.py` checks, from the service's access log, that every
operation's first request succeeded, that attacks followed, and that they weren't stopped by stale ETags or conflicts.

ZAP needs valid requests to start from, so `prepare.py` creates synthetic data and puts its IDs into a copy of the
spec. **A new operation in the spec needs an entry there.**

Known limits: lifecycle and delete operations succeed once, so later attacks on them only reach the state check.
