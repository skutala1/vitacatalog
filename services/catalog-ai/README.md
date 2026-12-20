# catalog-ai

AI features for the catalog. The first one suggests attribute values from supplier label text. It never changes the
catalog: a person reviews the suggestions and saves them through `catalog-service` (ADR 0010).

The second one, the backfill, does this for up to 100 products per job, at half the price but up to 24 hours later
(ADR 0012). The results wait here until a person accepts or rejects them. See "Run a backfill".

The third one answers shoppers' questions about a product, with citations (ADR 0017). See "Product questions".

- **Stack:** Java 21, Spring Boot, PostgreSQL, the official Anthropic Java SDK
- **Built in:** Labs 4, 5 and 7. Still to come: ops log triage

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

# Questions need the scope catalog:read: ./dev-token.sh target/dev-auth "catalog:read catalog:write"
curl -X POST http://localhost:8082/api/v1/product-questions \
  -H "Authorization: Bearer $(cat target/dev-auth/token)" -H "Content-Type: application/json" \
  -d '{"productId": "22222222-2222-4222-8222-222222222222", "question": "Is it vegan?"}'

curl -X POST http://localhost:8082/api/v1/backfill-jobs \
  -H "Authorization: Bearer $(cat target/dev-auth/token)" -H "Content-Type: application/json" \
  -d '{"items": [{"productId": "11111111-1111-4111-8111-111111111111", "productType": "vitamin",
       "labelText": "Each softgel contains 0.05 mg cholecalciferol."}]}'
```

## Run it with the real Claude (costs money)

1. Start `catalog-service` (see its README) and create a product type with attributes. Its `dev-token.sh` also writes
   the token that this service uses to read the registry. It is valid for 8 hours. For questions, also start
   `search-indexer` and run its `dev-token.sh`, which writes the token for the search.
2. Sign in with `ant auth login`, or set `ANTHROPIC_API_KEY`. Without either, the service starts but every request
   answers 503 `ai-unavailable`.
3. `docker compose up -d --wait` starts this service's database on port 5434.
4. `./dev-token.sh`, then `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`, and call it as above.

Use synthetic labels only: the text is sent to the Claude API, and a backfill job also stores it.

## Run a backfill

Only one job can be open at a time.

1. `POST /backfill-jobs` submits the labels. If it answers 503 `ai-unavailable`, read `detail` before you try again: the
   batch may exist anyway, and a second one costs the same again.
2. `GET /backfill-jobs/{jobId}` says `completed` when every label has a result. The service asks Claude once a minute.
   Results that can't be collected within 7 days are given up, and the log has the batch id.
3. `GET /backfill-jobs/{jobId}/results` returns the labels with their suggestions.
4. `PUT /backfill-suggestions/{suggestionId}/decision` with `{"decision": "accepted"}` or `"rejected"` records a decision.
   It is final, and **it doesn't change the product:** save the value through `catalog-service`.

## Prompt caching

The instructions and the attribute list of a product type come first, in the system prompt, and are marked for caching.
Only the label follows. Later requests for the same product type read that prefix from the cache for a fraction of the
price, and start answering sooner.

- Suggestions keep it for 5 minutes, renewed by every hit. A backfill keeps it for an hour, as Anthropic advises for
  batches. Writing an entry for an hour costs more than for 5 minutes, and within a batch Anthropic gives hits only on a
  best-effort basis.
- Claude Opus 5.5 caches nothing shorter than 512 tokens. The instructions are about half of that, so a product type
  with only a few attributes isn't cached: `cacheWriteTokens` stays 0.
- Every answer logs `cacheWriteTokens` and `cacheReadTokens`. If reads stay at 0 for one product type, something in the
  prefix changes between requests. Keep `LabelPrompt` deterministic: no timestamps, attributes sorted by code (`AttributeRegistry`
  sorts them, whatever order catalog-service sends), and the schema's keys sorted.
- A changed attribute definition, model or effort starts a new cache entry.

## Product questions

`POST /api/v1/product-questions` with a product ID and a question of up to 300 characters (ADR 0017). It needs the scope
`catalog:read`, which is all the public BFF has.

1. `search-indexer` returns the product and up to 4 other active products that share a word with the question.
2. Each product goes to Claude as a search result, one text block per fact (name, brand, form, dietary tags, pack sizes,
   description), with citations on. The instructions come first and the question last.
3. The answer contains only text that carries a citation. Anything Claude wrote without one is dropped, and an answer
   with no citation at all counts as `not-in-sources`. A citation proves that the quote exists, not that the sentence
   follows from it.
4. Claude answers with a marker for questions about health or medicines, for off-topic questions and when the products
   don't answer. The service turns the marker into a fixed text of its own (`ask-a-professional`, `off-topic`,
   `not-in-sources`). A refusal by Claude's safety classifiers also counts as `not-in-sources`.

Structured outputs can't be used here: the API refuses them together with citations. So the tests check what the service
does with each kind of answer, not whether Claude uses the markers correctly. That needs an evaluation with real calls.
Attributes aren't in the search index (ADR 0014), so questions about ingredients or strength get `not-in-sources`.

Questions and answers are never logged. The log has the outcome, the number of citations and token counts.

`max-tokens` is 400 and includes Claude's thinking, which can't be switched off on this model. If answers get cut off
(`ai-answer-unusable`), raise `CATALOGAI_QUESTIONS_MAXTOKENS`.

## Settings

| Setting | Meaning |
|---|---|
| `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI` | Identity provider that issues our callers' tokens (ADR 0007). Required in shared environments. |
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | This service's PostgreSQL database. Required. |
| `CATALOGAI_CATALOG_BASEURL` | `catalog-service`, including `/api/v1`. Required. |
| `CATALOGAI_CATALOG_TOKENFILE` | File with a token for `catalog-service` with the scope `catalog:read`. Read for every call. Required. |
| `CATALOGAI_SEARCH_BASEURL` | `search-indexer`, including `/api/v1`. Required. |
| `CATALOGAI_SEARCH_TOKENFILE` | File with a token for `search-indexer` with the scope `catalog:read`. Read for every call. Required. |
| `CATALOGAI_CLAUDE_MODEL`, `CATALOGAI_CLAUDE_EFFORT` | Default: `claude-opus-5-5`, `medium` |
| `CATALOGAI_QUESTIONS_EFFORT`, `CATALOGAI_QUESTIONS_MAXTOKENS` | For product questions. Default: `low`, `400` |
| `CATALOGAI_BACKFILL_COLLECTINTERVAL` | How often to ask whether a batch is finished. Default: `1m` |

The other defaults are in `application.yml`.

## Reading the result

- `suggestions` passed the registry's rules, and their `quote` is in the label text. They can still be wrong.
- `rejected` lists answers that failed a check, with the reason but without the value.
- Claude can decline a label. Another Claude model then gets a try, and `model` says which one answered.
