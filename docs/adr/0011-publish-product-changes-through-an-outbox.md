# 11. Publish product changes to Kafka through an outbox

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

`search-indexer` has to keep its index in step with the catalog, and other services may need the same later. `catalog-service` doesn't publish its changes yet.

**How to get a change out of the service**

- **Write to the database and to Kafka in the same request.** If the second write fails, the two disagree, and nothing notices.
- **Let consumers poll the API.** Nothing to build here, but the product list has no "changed since" filter, deleted products just disappear, and every consumer adds load.
- **Change data capture (Debezium).** Catches every change, but adds another system to run and turns our table layout into a public contract.
- **A transactional outbox.** The change and a note about it are saved in one transaction, and a relay publishes the note afterwards. No new system besides Kafka, but every write has to remember the note.

**What to publish**

- **What happened** ("variant discontinued"). Gives a history, but every consumer has to rebuild the product from many event types, in the right order.
- **Only the ID.** Small, but every consumer has to call the API for every change.
- **The product's current state, with its variants.** Consumers just replace what they have. Messages are larger, and steps in between can be skipped.

## Decision

We will use a **transactional outbox** and publish each product's **current state** to Kafka.

- **Outbox:** every write to a product or its variants also inserts the product's ID into a `product_outbox` table, in the same transaction.
- **Relay:** a scheduled job in `catalog-service` reads the waiting IDs and those products in one `REPEATABLE READ` transaction, publishes them, and deletes the outbox rows once Kafka confirms. A PostgreSQL advisory lock lets only one instance publish at a time, so an older state can't overtake a newer one.
- **Topic:** `catalog.products.v1`, keyed by product ID and compacted, so Kafka keeps the latest state of every product. A deleted product becomes a message without a value (a tombstone).
- **Message:** JSON with the product and all its variants, in every lifecycle state. Its schema is a reviewed file next to the OpenAPI spec, in the spirit of ADR 0003. An incompatible change gets a new topic (`v2`).
- **Broker:** Apache Kafka, in `infra/compose.yaml` and in tests. Redpanda speaks the same protocol, but its license isn't open source.

Attribute definitions and product types aren't published yet. Consumers read them from the API with the `catalog:read` scope.

## Consequences

- A change is never lost: if Kafka is down, writes still work and the notes wait in the outbox.
- **Messages can arrive twice,** so consumers must be able to apply the same state again. Replacing the stored product does that.
- A new consumer, or a rebuilt index, reads the topic from the start. Products that already exist are published by adding their IDs to the outbox once, in the migration that creates it.
- There is no history of what changed. Auditing needs its own decision.
- The topic contains drafts. Consumers that serve shoppers must drop everything that isn't `active`, and access to the topic has to be limited in shared environments.
- A write path that forgets the outbox would leave the index out of date. A test will call every operation in the spec that changes a product or variant, and check that it adds an outbox row.
- The index follows with a short delay, normally about a second. A growing outbox is the sign of trouble, and the service has no metrics or alerts for it yet.
- If an attribute's `searchable` or `filterable` flag changes, `search-indexer` won't hear about it. Publishing definitions is the likely next step.
- Two new dependencies: Spring Boot's Kafka starter, and Testcontainers' Kafka module for tests. Kafka becomes part of the local environment.
