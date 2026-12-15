# VitaCatalog

VitaCatalog is a personal reference implementation of a product-catalog platform for a health and supplements store, built to production standards. It demonstrates:

- **AI-assisted SDLC:** Claude Code with a golden path, project skills, hooks and permission guardrails
- **Catalog modernization:** a strangler-fig migration from a legacy monolith to domain services
- **Full-stack ownership:** Java, .NET, event streaming, search, React front ends, observability and CI/CD

> All product data is synthetic or public. No proprietary code or data is used.

## Architecture

```mermaid
flowchart LR
    subgraph Clients
        SF[Storefront<br/>React]
        AD[Admin UI<br/>React]
    end

    SF --> BFF[BFF / Gateway]
    AD --> AB[admin-bff]
    AB --> CS

    BFF --> CS[catalog-service<br/>Spring Boot]
    BFF --> PA[pricing-availability<br/>.NET 10]
    BFF --> AI[catalog-ai<br/>Spring Boot]
    BFF -. strangler-fig routing .-> LC[legacy-catalog<br/>monolith]

    CS --> PG[(PostgreSQL<br/>JSONB)]
    PA --> RD[(Redis)]
    AI --> CL[[Claude API]]

    CS -- transactional outbox --> K{{Kafka}}
    K --> SI[search-indexer]
    SI --> OS[(OpenSearch)]
    BFF --> SI

    CS & PA & AI & SI -. OTLP .-> OT[OpenTelemetry Collector] --> GR[Grafana stack]
```

## Components

| Component | Stack | Responsibility |
|---|---|---|
| `services/legacy-catalog` | Deliberately messy monolith | Starting point for the strangler-fig migration |
| `services/catalog-service` | Java 21, Spring Boot, PostgreSQL + JSONB, Flyway, OpenAPI, Testcontainers | Source of truth for products, variants, attributes and content |
| `services/pricing-availability` | .NET 10 minimal API, Redis | Region- and currency-specific offers, stock availability |
| `services/search-indexer` | Java 21, Spring Boot, Kafka, OpenSearch | Keeps the search index in sync with catalog changes; search API |
| `services/catalog-ai` | Spring Boot, Anthropic Java SDK | Attribute enrichment, product Q&A, log triage |
| `web/bff` | Node 26, TypeScript, Fastify | Aggregates services for the UIs and routes legacy traffic |
| `web/storefront` | React, TypeScript, Vite | Product list page, product detail page, search |
| `web/admin-bff` | Node 26, TypeScript, Fastify | Staff login, and the only way from the admin UI to the catalog |
| `web/admin` | React, TypeScript, Vite | Catalog administration |
| `infra` | Docker Compose, OpenTelemetry, Grafana | Local environment and observability |

## Domain model

- **Product → Variant/SKU → Offer.** An offer is the price of a SKU for a given region and currency.
- **Attribute registry.** Frequently queried fields are typed columns. The long tail of attributes lives in JSONB and is validated against the registry.
- **Localized content** with locale fallback (for example `fr-CA → fr → en`).
- **Country shipping restrictions** per product or SKU.
- **Lifecycle states:** `draft → active → discontinued`.

## Repository layout

```
docs/adr/        Architecture Decision Records
services/        Back-end services (Java, .NET)
web/             BFF and React front ends
infra/           Local environment and observability
```

## Roadmap

- [x] Lab 0: Repository setup, Claude Code configuration, permission guardrails
- [x] Lab 1: Catalog service (data model, migrations, OpenAPI, CRUD, Testcontainers)
- [x] Lab 2: Guardrails (hooks, project skills, reviewer subagent, read-only MCP)
- [x] Lab 3: CI/CD (GitHub Actions, AI PR review, SAST/SCA/DAST)
- [ ] Lab 4: AI attribute enrichment (structured outputs, prompt caching, batch backfill)
- [ ] Lab 5: Product Q&A on the product page (RAG with citations, safe refusals)
- [ ] Lab 6: Red-team testing (prompt injection suite, threat model)
- [ ] Lab 7: Ops log triage and token optimization

## Decisions

Architecturally significant decisions are recorded in [`docs/adr/`](docs/adr/).
