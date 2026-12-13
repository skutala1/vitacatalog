# admin-bff

The server behind the admin site. It handles the staff login and passes a fixed list of operations on to
`catalog-service`, with a token that never reaches the browser (ADR 0014).

- **Stack:** Node 26, TypeScript, Fastify, `@fastify/cookie`
- **Still to come:** accounts per person, changing product types and attribute definitions

The contract is `openapi/admin-api.yaml` (spec-first, ADR 0003). Product schemas are references to `catalog-service`'s spec.

## Build

```sh
npm ci
npm run verify         # generates types from the spec, then type check, lint and tests
```

The tests use a fake `catalog-service`. They need no Docker and no token.

## Run locally

1. Start `catalog-service` (see its README). Its `dev-token.sh` also makes the signing key for the next step.
2. In this directory, choose a password with at least 12 characters:

```sh
./dev-token.sh         # valid for 8 hours. Windows: run it in Git Bash
ADMIN_PASSWORD='choose-your-own' npm run dev      # http://localhost:8091
```

`dev-token.sh` writes a token with `catalog:read` and `catalog:write` to `.dev-auth/token`. If `catalog-service` runs
from another checkout, pass its directory: `./dev-token.sh <path>/services/catalog-service`.

Use it through the admin site (`web/admin`). Other clients are refused when they try to change something, because the
server only accepts changes that a browser marks as coming from the site itself.

## Settings

| Setting | Meaning |
|---|---|
| `ADMIN_PASSWORD` | Password of the shared staff account, at least 12 characters. Required, also for local runs. |
| `ADMIN_CATALOG_BASE_URL` | `catalog-service`, including `/api/v1`. Required. Use `https` outside a local machine: every call carries the token. |
| `ADMIN_CATALOG_TOKEN_FILE` | File with a token that holds `catalog:read` and `catalog:write`. Read for every call. Required. |
| `ADMIN_CATALOG_TIMEOUT_MS` | Time limit per call to `catalog-service`. Default: 5000 |
| `ADMIN_COOKIE_SECURE` | `false` sends the login cookie without HTTPS. Only for local use. Default: `true` |
| `ADMIN_HOST`, `ADMIN_PORT` | Default: `127.0.0.1`, `8091` |

`npm run dev` sets the required ones for local use, except the password. `npm start` sets none.

## Limits

- Everyone shares one account, so there is no record of who changed what. Don't use this in a shared environment.
- Logins are kept in memory: one instance only, and a restart logs everyone out.
- After 5 wrong passwords in a row, all logins are refused for 30 seconds.
