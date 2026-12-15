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
| `kafka` | `apache/kafka:4.4.0` | `127.0.0.1:9092` | catalog-service, search-indexer |
| `opensearch` | `opensearchproject/opensearch:3.10.1` | `127.0.0.1:9200` | search-indexer (`local` profile) |
| `catalog-db-mcp` | `bytebase/dbhub:2.2.0` | none (stdio) | Claude Code, through `.mcp.json` |

Credentials in `compose.yaml` are local-only throwaways, overridable with environment variables. Never put real secrets there.

## Read-only database access for Claude Code

`.mcp.json` starts `catalog-db-mcp` ([DBHub](https://github.com/bytebase/dbhub)) so Claude can query the local catalog database. Writes are blocked twice:

1. **The boundary:** it connects as `catalog_readonly`, a role with SELECT only (`catalog-db/01-readonly-role.sql`).
2. **A guardrail:** DBHub rejects non-read SQL and uses read-only transactions (`catalog-db-mcp/dbhub.toml`).

PostgreSQL creates the role only when the data volume is empty. If your volume is older than the script, or you change `CATALOG_READONLY_PASSWORD`, run it once (safe to repeat):

```sh
docker compose -f infra/compose.yaml up -d --wait
docker compose -f infra/compose.yaml exec -T catalog-db sh -c 'psql -U catalog -d catalog -f /docker-entrypoint-initdb.d/01-readonly-role.sql'
```

The database must be running before Claude Code starts the server; otherwise the server exits. Start the database, then reconnect with `/mcp`. Claude Code asks you to approve the server the first time.

Query results go into Claude's context, so point this only at the local database with synthetic data.
