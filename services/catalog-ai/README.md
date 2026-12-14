# catalog-ai

AI features for the catalog. The first one suggests attribute values from supplier label text. It never changes the
catalog: a person reviews the suggestions and saves them through `catalog-service` (ADR 0010).

The second one, the backfill, does this for up to 100 products per job (ADR 0012). **It isn't finished:** jobs can be
submitted, but their results aren't collected yet, so a job stays `running` and blocks the next one.

- **Stack:** Java 21, Spring Boot, PostgreSQL, the official Anthropic Java SDK
- **Built in:** Labs 4, 5 and 7. Still to come: the backfill's results and review, prompt caching, product Q&A with citations, ops log triage

## Build

Requires JDK 21 and Docker, for a PostgreSQL that the tests start themselves. Maven comes from the wrapper (ADR 0002).

```sh
./mvnw verify          # Windows: mvnw.cmd verify
```

The tests use fake servers instead of Claude and `catalog-service`. They need no credentials and cost nothing.

The build generates the server interface from `src/main/resources/openapi/catalog-ai-api.yaml`, and the client for
`catalog-service` from `../catalog-service/src/main/resources/openapi/catalog-api.yaml` (ADR 0003).

## Try it for free

This runs the service with the fake servers and a throwaway database (needs Docker). The fake Claude gives the same answer to every label, so this shows how the
service behaves, not how good Claude is.

```sh
./dev-token.sh         # once, and again after a clean. Windows: run it in Git Bash
./mvnw spring-boot:test-run -Dspring-boot.run.main-class=dev.vitacatalog.catalogai.DemoApplication
```

In a second terminal:

```sh
curl -X POST http://localhost:8082/api/v1/attribute-suggestions \
  -H "Authorization: Bearer $(cat target/dev-auth/token)" -H "Content-Type: application/json" \
  -d '{"productType": "vitamin", "labelText": "Each softgel contains 0.05 mg cholecalciferol."}'

curl -X POST http://localhost:8082/api/v1/backfill-jobs \
  -H "Authorization: Bearer $(cat target/dev-auth/token)" -H "Content-Type: application/json" \
  -d '{"items": [{"productId": "11111111-1111-4111-8111-111111111111", "productType": "vitamin",
       "labelText": "Each softgel contains 0.05 mg cholecalciferol."}]}'
```

## Run it with the real Claude (costs money)

1. Start `catalog-service` (see its README) and create a product type with attributes. Its `dev-token.sh` also writes
   the token that this service uses to read the registry. It is valid for 8 hours.
2. Sign in with `ant auth login`, or set `ANTHROPIC_API_KEY`. Without either, the service starts but every request
   answers 503 `ai-unavailable`.
3. `docker compose up -d --wait` starts this service's database on port 5434.
4. `./dev-token.sh`, then `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`, and call it as above.

Use synthetic labels only: the text is sent to the Claude API, and a backfill job also stores it.

Don't submit backfill jobs here yet: Claude would charge for a batch whose results nothing collects.

## Settings

| Setting | Meaning |
|---|---|
| `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI` | Identity provider that issues our callers' tokens (ADR 0007). Required in shared environments. |
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | This service's PostgreSQL database. Required. |
| `CATALOGAI_CATALOG_BASEURL` | `catalog-service`, including `/api/v1`. Required. |
| `CATALOGAI_CATALOG_TOKENFILE` | File with a token for `catalog-service` with the scope `catalog:read`. Read for every call. Required. |
| `CATALOGAI_CLAUDE_MODEL`, `CATALOGAI_CLAUDE_EFFORT` | Default: `claude-opus-5-5`, `medium` |

The other defaults are in `application.yml`.

## Reading the result

- `suggestions` passed the registry's rules, and their `quote` is in the label text. They can still be wrong.
- `rejected` lists answers that failed a check, with the reason but without the value.
- Claude can decline a label. Another Claude model then gets a try, and `model` says which one answered.
