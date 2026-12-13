# legacy-catalog

A deliberately messy monolith that stands in for an aging catalog system. It is the starting point for the strangler-fig migration, in which traffic moves route by route to `catalog-service`.

**Messy in design, not insecure** ([ADR 0008](../../docs/adr/0008-legacy-catalog-deliberately-messy-but-secure.md)). The quirks below are on purpose and pinned by tests. Anything else that looks wrong is a bug. Don't copy patterns from here into other services.

- **Stack:** Java 21, Spring Boot, Thymeleaf, `JdbcTemplate`, PostgreSQL

## Build

Requires JDK 21 and Docker (the tests start a real PostgreSQL 18).

```sh
./mvnw verify          # Windows: mvnw.cmd verify
```

## Run locally

From this directory:

```sh
docker compose up -d --wait
export LEGACY_ADMIN_PASSWORD="$(openssl rand -hex 16)"     # at least 12 characters
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

Open <http://localhost:8081/products>, or <http://localhost:8081/admin/products> to log in as `admin` with that password. The service doesn't start without the password.

| What | Port | Override |
|---|---|---|
| Application | `127.0.0.1:8081` | `SERVER_PORT`, `SERVER_ADDRESS` |
| Database | `127.0.0.1:5433` | `LEGACY_DB_PORT` |

`schema.sql` and `data.sql` run on every start and skip what exists. After changing them, recreate the database: `docker compose down -v`.

## Routes

| Route | What | Access |
|---|---|---|
| `GET /products` | List: `q`, `category`, `sort` (`price`, `new`), `region` (`US`, `CA`, `UK`), `page` | Public |
| `GET /products/{id}` | Product page | Public |
| `GET /api/products` | JSON list: `q`, `region` | Public |
| `GET /api/products/{id}` | JSON detail | Public |
| `/admin/products/**` | List, create and edit, with prices and stock | Login |

**First candidates to migrate:** the two JSON routes. They are read-only, and the tests describe their output exactly. The admin form is the hardest, because it writes products, prices and stock together.

## Deliberate quirks

| # | Quirk | Pinned in |
|---|---|---|
| 1 | **Two answers to "what does it cost?"** The page ignores sale prices that are zero or above the normal price, converts US prices to CAD at a fixed 1.35, and doesn't sell without a UK price. The JSON takes any sale price and returns the US amount under another currency. The page accepts `ca`, the JSON only `CA`; both treat unknown regions as US. | `StorefrontQuirksTests` |
| 2 | **Two sources of stock.** The list and the JSON use `products.stock`; the product page adds up `inventory`. The list hides products without stock; the JSON list doesn't. | `StorefrontQuirksTests` |
| 3 | Discontinued products keep their page, but their JSON is 404. | `StorefrontQuirksTests` |
| 4 | The page searches name, brand and description; the JSON only the start of the name. In both, `%` and `_` work as wildcards. | `StorefrontQuirksTests` |
| 5 | Categories, forms, sizes and tags are free text with many spellings, and filters miss them. | `StorefrontQuirksTests` |
| 6 | Every size is its own product. `master_id` links some of them, including other flavors, and misses duplicates. | `StorefrontQuirksTests` |
| 7 | Sorting by price ignores sale prices. | `StorefrontQuirksTests` |
| 8 | Create always makes a pending product and puts its stock in both places. Editing stock changes `products.stock` and leaves `inventory` alone. | `AdminQuirksTests` |
| 9 | Create refuses a used SKU and a price of 0; edit accepts both. The database has no constraint for either. | `AdminQuirksTests` |
| 10 | No version check: the last save wins. | `AdminQuirksTests` |
| 11 | A refused form comes back with status 200. | `AdminQuirksTests` |
| 12 | A `page` that isn't a valid number means page 1. The JSON list has no pages and stops at 100. | `StorefrontQuirksTests` |
| 13 | Edit replaces every field, so one missing from the request is emptied. Nothing checks that `master_id` exists or that a sale price is lower. | `AdminQuirksTests` |
| 14 | In the JSON, missing tags are `""`. Every other missing value is `null`. | `StorefrontQuirksTests` |

Also on purpose, but structural: SQL and rules live in the controllers, code is duplicated between them, creating a product isn't one transaction, and there is no OpenAPI spec.

## Not allowed, even here

`SecurityTests` covers these: bound SQL parameters, escaped output, CSRF protection, a login for `/admin`, and no user input in the log. Data is synthetic only.

**Known limits:** one shared admin account, no limit on login attempts, and no HTTPS. It is a local stand-in, not something to deploy.
