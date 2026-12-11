# 4. Use Spring Data JPA for catalog-service persistence

- **Status:** Accepted
- **Date:** 2026-12-11

## Context

`catalog-service` stores products, variants, product types and the attribute registry in PostgreSQL. The schema is owned by Flyway migrations (append-only, per CLAUDE.md). The service needs:

- optimistic locking on every write (`version` column, surfaced as `ETag` / `If-Match`);
- JSONB `attributes` columns and a `text[]` `dietary_tags` column;
- keyset pagination on product and attribute-definition lists;
- lifecycle operations that change a product and several of its variants in one transaction.

The options considered were plain Spring JDBC (`JdbcClient`), Spring Data JDBC and Spring Data JPA (Hibernate).

Plain JDBC keeps every SQL statement visible in review, at the cost of hand-written row mapping and locking. Spring Data JDBC needs custom converters for JSONB and arrays, and its aggregate model fits poorly with variants having their own endpoints. JPA gives `@Version` locking, repositories and native mappings for JSONB and arrays (`@JdbcTypeCode`) with the least code. Its risk is behavior that doesn't show in the code: dirty checking, lazy loading, cascades and generated SQL. That matters in a repo where most code is written by an AI assistant and reviewed by a person.

## Decision

We will use **Spring Data JPA** (Hibernate, via `spring-boot-starter-data-jpa`) in `catalog-service`, with these guardrails:

- **Flyway owns the schema.** `spring.jpa.hibernate.ddl-auto=validate`: Hibernate checks entities against the migrated schema and never changes it.
- **No open session in view.** `spring.jpa.open-in-view=false`. Entities don't leave the service layer: controllers map them to the generated API models.
- **Few associations.** A variant refers to its product by id (a plain column), and a product has no variants collection. Variants are loaded with explicit repository queries. No cascades across aggregates. Product type → attribute rows are the one owned collection.
- **Locking through `@Version`.** The `If-Match` value is compared with the entity's version before changes are applied. Hibernate's version check then catches concurrent writes.
- **Explicit transactions.** `@Transactional` sits on service methods, not on controllers or repositories.
- **Schema rules stay in the database too.** Check, unique and foreign-key constraints in the migrations back up the Java validation. They are the last line of defense, not the main validation path (which returns proper problem details).

## Consequences

- Less persistence code than plain JDBC: repositories, `@Version` and JSONB/array mappings come built in.
- The SQL Hibernate generates is not visible in review. Tests run against real PostgreSQL (Testcontainers), and SQL logging can be enabled in tests when a query needs checking.
- The guardrails above are conventions. Lab 2's reviewer subagent should check for them, for example new bidirectional associations, `FetchType.EAGER` or cascades.
- Switching to plain JDBC later would mean rewriting the repositories but not the schema, since Flyway owns it.
