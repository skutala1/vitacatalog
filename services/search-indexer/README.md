# search-indexer

Keeps the search index in sync with catalog changes. It consumes events that `catalog-service` publishes through a transactional outbox.

- **Planned stack:** outbox → Kafka/Redpanda → OpenSearch
- **Built in:** a later lab
