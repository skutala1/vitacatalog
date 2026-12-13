# 7. Require access tokens with scopes on every API call

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

`catalog-service` has had no login since Lab 1: anyone who can reach it can change or delete the catalog. The domain model left access control for the product type and attribute endpoints to a later step. It also keeps a CodeQL alert open, because anyone can submit the regular expressions that the attribute registry stores and runs.

The callers are other services: the BFF, the search indexer and `catalog-ai`. Shoppers and staff never call this service directly.

The options considered:

- **Users and passwords in this service.** It would store personal data and secrets, which this project avoids, and every new service would need its own copy.
- **An API key per caller.** Simple, but keys don't expire by themselves, have to be stored and rotated, and carry no permissions unless we build that.
- **Trust the network or a gateway.** Nothing to build here, but one wrong network rule opens the whole catalog, and the service can't tell callers apart.
- **OAuth2 access tokens (JWT) from an identity provider.** Short-lived and signed, with permissions inside. The service only needs the provider's public keys. It does need an identity provider in every shared environment.

## Decision

We will require an **OAuth2 access token (JWT)** on every request, checked with Spring Security's resource server.

- The service checks the signature, expiry, issuer and audience (`catalog-service`). It stores no users, passwords or sessions.
- Each operation needs one scope. Scopes don't include each other.

  | Scope | Allows |
  |---|---|
  | `catalog:read` | All reads, including drafts |
  | `catalog:write` | Creating, changing and deleting products and variants |
  | `catalog:admin` | Creating, changing and deleting product types and attribute definitions |

- **The spec lists the scope of every operation** (ADR 0003). The rules live in one place, `SecurityConfig`, and everything they don't name is refused.
- **Missing settings stop the service from starting.** There is no switch that turns access control off.
- Local runs and the DAST scan use a throwaway key from `dev-token.sh`.

Which identity provider to use is a separate decision. It isn't needed until there is a shared environment.

## Consequences

- **This breaks every existing caller:** requests without a token now get 401. No consumer has been built yet, so this is the cheapest time to do it.
- `ApiSecurityTests` reads the spec and checks every operation without a token, with the wrong scopes and with the right one. An operation without a scope, or with a rule that doesn't match, fails the build.
- A token stays valid until it expires, even if the caller is blocked in the meantime. Tokens should be short-lived.
- If the provider's keys can't be fetched, the API answers 503. It never falls back to open access.
- `catalog:read` shows drafts. The BFF has to filter by lifecycle state before anything reaches a shopper.
- The service knows which client called, not which person. Auditing who changed what needs its own decision.
- CSRF protection is switched off, because the only credential is a header that browsers don't send by themselves. CodeQL reports this, and the alert has to be dismissed with that reason.
- Two new dependencies: Spring Boot's OAuth2 resource server starter and its test starter.
