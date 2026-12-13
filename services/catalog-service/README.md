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

Every request needs an access token (ADR 0007). Make the signing key before the first start, because the service
doesn't start without it, then call the API:

```sh
TOKEN=$(./dev-token.sh)                                    # Windows: run it in Git Bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/product-types
```

The key and token are in `target/dev-auth/`, so run the script again and restart after a `clean`. A second argument
limits the scopes: `./dev-token.sh target/dev-auth "catalog:read"`. In a shared environment, set
`SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI` to the identity provider instead.

## Database

- Flyway owns the schema: `src/main/resources/db/migration`. Migrations are append-only once applied.
- `product_outbox` lists products whose current state still has to be published (ADR 0011). Every write to a product
  or variant adds a row, and the relay deletes it once Kafka has confirmed the message.
- Persistence uses Spring Data JPA with guardrails (ADR 0004): `ddl-auto=validate`, no open session in view, no cross-aggregate associations or cascades.
- Check, unique and foreign-key constraints back up the service's validation. `SchemaMigrationTests` covers them.

## Product events

`ProductRelay` publishes the current state of every changed product, with its variants, to the Kafka topic
`catalog.products.v1` (ADR 0011). The messages are described in `src/main/resources/openapi/catalog-events.yaml`, and
their Java classes are generated from it. To change a message, change that file first.

- Without Kafka the API keeps working: changes wait in `product_outbox`, and the log says how many.
- Set `SPRING_KAFKA_BOOTSTRAP_SERVERS` in each environment. `CATALOG_RELAY_ENABLED=false` turns the relay off.
- **A product that can't be published blocks the ones behind it,** for example one whose message is over 5 MiB. Nothing is
  skipped silently. The sign is an error or warning from the relay that repeats while Kafka is up.

To see the messages of the local setup:

```sh
docker compose -f ../../infra/compose.yaml exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic catalog.products.v1 --from-beginning
```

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
./dev-token.sh target/dast-auth
docker compose -f dast/compose.yaml up --exit-code-from zap
docker compose -f dast/compose.yaml down -v
```

Reports are written to `target/dast/` (`report.html`, `coverage.md`). The scan fails on any finding of Low risk or
higher, and also when it didn't really test the API: `coverage.py` checks, from the service's access log, that every
operation's first request succeeded, that attacks followed, and that they weren't stopped by stale ETags or conflicts.

ZAP needs valid requests to start from, so `prepare.py` creates synthetic data and puts its IDs into a copy of the
spec. **A new operation in the spec needs an entry there.**

Known limits: lifecycle and delete operations succeed once, so later attacks on them only reach the state check.
