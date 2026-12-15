# bff

The backend-for-frontend of the storefront. It reads products from `catalog-service` and returns only what shoppers may
see: active products and variants, without internal fields. The browser never gets an access token (ADR 0016).

- **Stack:** Node 26, TypeScript, Fastify
- **Still to come:** prices and stock, search, AI features, rate limits, strangler-fig routing to `legacy-catalog`

## API

The contract is `openapi/bff-api.yaml` (spec-first, ADR 0003). It is public and read-only:

- `GET /api/v1/products?limit=20&cursor=...`: one page of active products
- `GET /api/v1/products/{slug}`: one active product with its active variants

## Build

```sh
npm ci
npm run verify         # generates types from the specs, then type check, lint and tests
```

The tests use a fake `catalog-service`. They need no Docker and no token. Node runs the TypeScript files directly, so
there is no compile step.

## Run locally

1. Start `catalog-service` (see its README). Its `dev-token.sh` also makes the signing key for the next step.
2. In this directory:

```sh
./dev-token.sh         # valid for 8 hours. Windows: run it in Git Bash
npm run dev            # http://localhost:8090/api/v1/products
npm run seed           # optional: synthetic products in the local catalog
```

`dev-token.sh` writes a token with only the `catalog:read` scope to `.dev-auth/token`. If `catalog-service` runs from
another checkout, pass its directory: `./dev-token.sh <path>/services/catalog-service`.

`npm run seed` writes through the API of `localhost:8080`, with the all-scopes token of `catalog-service`'s
`dev-token.sh` (another file: `npm run seed -- <token file>`). It adds 24 active products, and a draft and a
discontinued one that must never show up here.

## Settings

| Setting | Meaning |
|---|---|
| `BFF_CATALOG_BASE_URL` | `catalog-service`, including `/api/v1`. Required. Use `https` outside a local machine: every call carries the token. |
| `BFF_CATALOG_TOKEN_FILE` | File with a token for `catalog-service` that holds only `catalog:read`. Read for every call. Required. |
| `BFF_CATALOG_TIMEOUT_MS` | Time limit per call to `catalog-service`. Default: 5000 |
| `BFF_HOST`, `BFF_PORT` | Default: `127.0.0.1`, `8090` |

`npm run dev` sets the required ones for local use. `npm start` doesn't, and stops if one is missing.

## Logs

One JSON line per request with the method, route, status and duration. URLs, parameters, caller addresses and the token
are never logged. A 503 logs its reason, such as `answered 401` (token expired or refused).
