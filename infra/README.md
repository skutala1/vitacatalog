# infra

The local environment and observability: Docker Compose for PostgreSQL, Redis, Kafka/Redpanda and OpenSearch, plus the OpenTelemetry Collector → Grafana stack.

- **Built in:** incrementally, as each service needs it

## Usage

```sh
docker compose -f infra/compose.yaml up -d     # start
docker compose -f infra/compose.yaml down      # stop (data volume kept)
docker compose -f infra/compose.yaml down -v   # stop and delete data
```

| Service | Image | Port | Used by |
|---|---|---|---|
| `catalog-db` | `postgres:18-alpine` | `127.0.0.1:5432` (`CATALOG_DB_PORT`) | catalog-service (`local` profile) |

Credentials in `compose.yaml` are local-only throwaways, overridable with environment variables. Never put real secrets there.
