# 15. Give the admin UI its own BFF with a staff login

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

Staff need a website to manage products. It has to see drafts and change the catalog, so it needs a token with `catalog:write` (ADR 0007). That token can't go to the browser, and the BFF for the storefront is public and read-only (ADR 0012).

**Where the admin API runs.** The options considered:

- **In the existing BFF,** under its own path. One service less. But a public server would then hold a token that can change products, and one wrong rule would open it to everyone.
- **In a server of its own.** One more service to run, and some code exists twice. The public BFF stays harmless.

**How staff log in.** The options considered:

- **An identity provider,** for example Keycloak. Every person has an account, and access can be taken away per person. ADR 0007 leaves that choice open, and it is a large step for a site that only runs locally.
- **One shared account** with a password from the environment, as in `legacy-catalog` (ADR 0008). Quick, but nobody can tell who changed what.

## Decision

We will build `web/admin-bff` as a separate server with the stack of ADR 0012. The admin UI in `web/admin` follows ADR 0013.

**What it offers**

- Products in every state, their variants, and the lifecycle actions. Product types and attribute definitions are read-only.
- **Only the operations in its spec are forwarded,** `web/admin-bff/openapi/admin-api.yaml`. It refers to `catalog-service`'s schemas instead of copying them, because staff may see all product fields.
- `ETag` and `If-Match` are passed on, so two people can't overwrite each other's changes unnoticed.
- `catalog-service`'s validation and conflict answers are passed on. If it refuses our token, the answer is 503, so that the site doesn't mistake it for an expired login.

**Login**

- One shared account. The password comes from `ADMIN_PASSWORD`, and the server doesn't start without at least 12 characters.
- After 5 wrong passwords in a row, logins are refused for 30 seconds.
- A login creates a random session ID, kept in the server's memory. It ends after 30 minutes without use, after 8 hours, at logout, and when the server restarts.
- The browser gets the ID in a cookie that scripts can't read (`HttpOnly`) and that other sites can't send (`SameSite=Strict`). It is `Secure` unless a local setting turns that off.
- **Every request that changes something must come from the admin site itself,** which the browser states in `Sec-Fetch-Site: same-origin`. The cookie rules alone don't cover this: browsers ignore the port, so the storefront on the same machine counts as the same site.

**Token.** It holds `catalog:read` and `catalog:write`, not `catalog:admin`. As in ADR 0012, it is read from a file for every call and never appears in answers or logs.

## Consequences

- The public BFF can't change anything, even if it is compromised.
- **There is no record of who changed what.** This login isn't good enough for a shared environment. That needs an identity provider and a new ADR.
- Anyone who can reach the server can block logins by sending wrong passwords. It therefore listens on the local machine only, unless a setting changes that.
- Sessions in memory mean one instance only, and a restart logs everyone out.
- Scripts can't use this API without pretending to be a browser. They should call `catalog-service` with their own token.
- Reading the token and calling `catalog-service` is now written twice. If a third server needs it, it should become a shared package.
- A breaking change in `catalog-service`'s spec can fail this build and the admin UI's.
- One new dependency: `@fastify/cookie`. The others are those of ADR 0012 and 0013.
- New local ports: 8091 for `web/admin-bff` and 5174 for `web/admin`.
