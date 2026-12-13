# 14. Search active products with OpenSearch, behind an API in search-indexer

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

The storefront needs to search products by text and narrow the results with filters. `catalog-service` publishes the current state of every product to the Kafka topic `catalog.products.v1` (ADR 0011), drafts included. `search-indexer` has to turn that topic into something shoppers can search.

**Where to search**

- **PostgreSQL full-text search in `catalog-service`.** No new system, and enough for a small catalog. But shopper traffic would then load the database that staff write to, and relevance, typo tolerance and filter counts would have to be built by hand.
- **Elasticsearch.** As capable as OpenSearch for this purpose, with a more complicated license.
- **OpenSearch.** Open source under Apache 2.0, and made for text relevance, typos and filter counts. It is one more system to run, and needs a lot of memory.

**Who queries the index**

- **The BFF, directly,** as the README's diagram shows. One network call fewer. But the index layout becomes a contract between two services in two languages, and the BFF needs credentials for the search engine.
- **`search-indexer`, through a small API.** Layout and queries stay in one place and change together. The service then has two jobs, and searches take an extra call.

## Decision

We will build `services/search-indexer` with **Java 21, Spring Boot and Maven** (ADR 0002). It fills an **OpenSearch** index from Kafka and offers **one read-only search operation**, which the BFF calls. Nothing else talks to OpenSearch.

- **API:** spec-first (ADR 0003). Access follows ADR 0007: tokens for the audience `search-indexer` with the scope `catalog:read`.
- **Only active products with at least one active variant are indexed,** and only their active variants. Any other state, or a message without a value, removes the product from the index.
- **First version:** text search over name, brand and description, with filters for brand, product type, form and dietary tags. Attributes are left out, because the registry can't mark yet which ones are safe to show to shoppers.
- **Repeated and late messages are harmless.** A document is replaced as a whole, with the product ID as its ID and the Kafka offset as its version. OpenSearch refuses a write that is older than what it has. The product's own version can't be used, because it stays the same when only a variant changes.
- **Failures stop, they don't skip.** An offset is committed only after OpenSearch has confirmed the write. If OpenSearch is down or a message can't be processed, the consumer keeps retrying, and logs the topic, partition and offset but never the content.
- **Rebuild:** a new index is filled from the start of the topic while the old one keeps serving, then an alias switches to the new one. Changing the index layout works the same way.
- **Message classes** are generated from `catalog-service`'s `catalog-events.yaml`.

## Consequences

- Search load and search failures don't touch `catalog-service`. The storefront can still list products while search is down.
- The index is a copy that can always be rebuilt, so it needs no backup.
- **Results are slightly out of date,** normally by a second or two. A product that was just discontinued can still be found for that long, or longer if Kafka or the indexer is down. The product page in the BFF still answers 404.
- **One message that can't be processed blocks the others in its partition,** so a discontinued product could stay visible. As with the relay, a repeating error in the log is the only sign until there are alerts.
- **If the indexer is down for longer than the topic keeps its deletion messages** (Kafka's default is one day), it can miss a deletion. The index must then be rebuilt.
- Offsets only order messages within a partition. If the topic is recreated or gets more partitions, the index must be rebuilt.
- The BFF needs a second token, for the audience `search-indexer`.
- The build reads `catalog-service`'s message schema from its folder, so a breaking change there can fail this build.
- The README's diagram changes: the BFF calls `search-indexer`, not OpenSearch.
- The local environment gets OpenSearch, with a limited heap, and the service needs its own ports, CI job, CodeQL and Dependabot entries, and a DAST decision.
- Dependencies: Spring Boot's starters for web, Kafka and the OAuth2 resource server, the OpenAPI generator, and `opensearch-java`, the official client. Tests use Testcontainers with real Kafka and OpenSearch.
- Tests must prove that drafts, discontinued products and inactive variants never appear in results, that an older message can't replace a newer one, and that a rebuild gives the same index.
