# search-indexer

Keeps an OpenSearch index of the products that shoppers can buy, and searches it. It reads the topic
`catalog.products.v1`, which `catalog-service` publishes (ADR 0011). The BFF is meant to be the only caller of the
search (ADR 0014), and `catalog-ai` the only caller of the question sources (ADR 0017).

- **Stack:** Java 21, Spring Boot, Kafka, OpenSearch
- **In the index:** active products with at least one active variant, and only their active variants. Attributes are left out.

## API

The contract is `src/main/resources/openapi/search-api.yaml` (spec-first, ADR 0003). It has two read-only operations:

- `GET /api/v1/products?q=vitamin+d3&form=softgel&dietaryTag=vegan`: active products, best match first
- `GET /api/v1/products/{productId}/question-sources?q=Is+there+a+vegan+version%3F`: the product, and up to 4 other
  active products that contain any word of the question, for `catalog-ai` to answer it from (ADR 0017). 404 if the
  product isn't in the index.

In a search, a product must have every word of `q` in its name, brand or description. A small typo is forgiven, unless
it is in the first letter. The filters are `brand`, `productType`, `form` and `dietaryTag`. Every call needs an access
token for the audience `search-indexer` with the scope `catalog:read` (ADR 0007).

While OpenSearch is down, or before the first index is ready, the answer is 503. Search texts and questions are
never logged.
The API isn't covered by the DAST scan yet.

## Build

Requires JDK 21 and Docker. Maven comes from the wrapper (ADR 0002).

```sh
./mvnw verify          # Windows: mvnw.cmd verify
```

## Run locally

```sh
docker compose -f ../../infra/compose.yaml up -d --wait
./dev-token.sh         # signing key and token, valid for 8 hours. Windows: run it in Git Bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
curl -H "Authorization: Bearer $(cat target/dev-auth/token)" "http://localhost:8083/api/v1/products?q=vitamin"
```

`catalog-service` has to run once to create the topic. Products show up here when they are active.

## Rebuild the index

Raise `search-indexer.generation` in `application.yml` and deploy. The service then fills the new index
`products-<generation>` from the start of the topic, while searches keep using the old one. The log says when searches
have moved to the new index. A rebuild is needed:

- after a change to `products-index.json` or `ProductDocument`. For the first, the service refuses to use the old index;
  **nothing notices the second.**
- if the service was down for more than a day: it may have missed a deletion.
- if the topic was recreated or got more partitions.

Then stop all instances of the old generation, and delete its index and consumer group
(`search-indexer-<old generation>`) by hand. To go back to an older version of the code, raise the number as well: an
instance doesn't move searches to a lower generation. If two generations switch at the same moment, the older one can
win briefly. The newer one corrects that at its next check, a few seconds later, as long as it is running.

## When it stops

`Stopped at catalog.products.v1-0, offset 123: ...` in the log means that this partition waits at this message, and
everything behind it too. The other partitions go on.

- **OpenSearch can't be used:** goes on by itself once OpenSearch is back.
- **Unreadable, or refused by OpenSearch:** fix the code or the index layout, or rebuild. If the message itself is
  wrong, stop the service, move the group past it with `kafka-consumer-groups.sh --reset-offsets`, and publish the
  product again. Until then, its document is out of date.

## Settings

| Setting | Meaning |
|---|---|
| `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI` | The identity provider. Required. |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | Kafka. Default: `localhost:9092` |
| `SEARCHINDEXER_OPENSEARCHURL` | OpenSearch. Required. |
| `SEARCHINDEXER_USERNAME`, `SEARCHINDEXER_PASSWORD` | Login for OpenSearch, if it asks for one. The URL must then use `https`, except on localhost. |
| `SEARCHINDEXER_GENERATION` | See above. Prefer changing it in `application.yml`, where it is reviewed. |

Switch off OpenSearch's automatic index creation for `products-*` in shared environments. If the index is deleted while
the service runs, OpenSearch would otherwise create one with a guessed layout.
