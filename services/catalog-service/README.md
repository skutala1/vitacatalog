# catalog-service

The source of truth for products, variants/SKUs, the attribute registry, localized content, shipping restrictions and lifecycle states.

- **Planned stack:** Java 21, Spring Boot (current stable), PostgreSQL with JSONB attributes, Flyway, OpenAPI, Testcontainers
- **Built in:** Lab 1

## Build

Requires JDK 21. Maven comes from the wrapper (ADR 0002); don't use a system `mvn`.

```sh
./mvnw verify          # Windows: mvnw.cmd verify
```

## API code generation

The HTTP contract is `src/main/resources/openapi/catalog-api.yaml` (spec-first, ADR 0003).
`openapi-generator-maven-plugin` generates the server interfaces (`dev.vitacatalog.catalog.api`) and
models (`dev.vitacatalog.catalog.api.model`) into `target/generated-sources/openapi` on every build.
Controllers implement the generated interfaces. To change the API, change the spec first.
