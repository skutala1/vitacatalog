# 12. Serve the storefront through a public, read-only BFF

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

The storefront needs products from `catalog-service`, but a browser can't call it directly. Every call needs an access token (ADR 0007), and a token in a browser can be copied by anyone. The `catalog:read` scope also shows drafts. ADR 0007 therefore leaves it to the BFF to filter by lifecycle state before anything reaches a shopper.

Shoppers have no accounts, so the BFF can't ask them for a token.

**Stack.** The options considered:

- **Spring Boot.** Reuses the patterns and CI of the Java services. It is heavier than a thin HTTP layer needs, and `web/` would have two toolchains.
- **Node, TypeScript and Fastify.** One language for everything in `web/`, and a good fit for a service that mostly makes HTTP calls. It is a new toolchain for the repository, and the patterns of the Java services have to be rebuilt.

**Product attributes.** The registry holds useful values such as potency, but can't mark an attribute as safe for shoppers. The options were to show all of them, to keep a list of allowed codes in the BFF, or to leave them out.

## Decision

We will build `web/bff` with **Node 26, TypeScript and Fastify**. Its first version has two operations: list products, and get one product by slug.

- **The API is public and read-only.** ADR 0007 protects `catalog-service` and stays as it is. The BFF needs no token from its callers, because it only returns what any shopper may see. Operations that change data or cost money need their own decision on access.
- **Only `active` products and variants are returned.** The BFF always asks for `lifecycleState=active`, callers can't change that, and it checks the state of every product and variant again before it answers. Draft, discontinued and unknown products get the same 404.
- **Responses are built field by field** from the BFF's own spec. Catalog responses are never passed through.
- **Attributes are left out** until the registry can say which ones are for shoppers.
- **The token stays on the server.** It holds only `catalog:read`, and is read from a file for every call, as in `catalog-ai` (ADR 0010). It never appears in responses, logs or error messages. Without the setting for that file, the BFF doesn't start.
- **Spec-first (ADR 0003).** The contract is `web/bff/openapi/bff-api.yaml`. TypeScript types for it and for `catalog-service` are generated from the two specs at build time and not committed.
- **If the catalog can't be read, the answer is 503** without the cause. That includes a missing or refused token. Nothing is cached.

## Consequences

- A browser never holds a credential, and one place decides what shoppers can see.
- TypeScript types disappear at runtime, so they can't prove that responses follow the spec. Tests check real responses against it. Others cover drafts, discontinued variants, extra catalog fields and token leaks.
- The product page is thin: no potency or flavor. Showing them needs a change in `catalog-service` first.
- `nextCursor` is passed on from `catalog-service`. It is only encoded, not encrypted, so anyone can read the creation time and ID of the last product on the page. The catalog was asked only for active products, so this reveals nothing about drafts.
- A product page takes two calls to `catalog-service`, one for the product and one for its variants. If the product is discontinued in between, no active variant is left and the answer is 404.
- Without a cache, a discontinued product disappears at once, but every page view reaches `catalog-service`, and the storefront is down when it is.
- **Anyone can call the BFF as often as they like.** Rate limits are needed before it is reachable from the internet.
- The build reads `catalog-service`'s spec from its folder, so a breaking change there can fail this build.
- npm is a new ecosystem here. It needs its own CI job, CodeQL language and Dependabot entry.
- Pricing, search, AI features, the admin UI and legacy routing come later. The admin UI needs a login, so it can't simply reuse this public API.
- Dependencies: `fastify` and `openapi-fetch` at runtime. For development: TypeScript, Vitest, ESLint, `openapi-typescript`, and `yaml` to read the spec in tests.
