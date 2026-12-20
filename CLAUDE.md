# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project
Personal reference implementation of a supplements product catalog, built to production standards.
Architecture, components and domain model: see README.md. Decisions: docs/adr/.

## Status
Only catalog-service, legacy-catalog, catalog-ai, search-indexer and everything in web/ have a build so far. Each service
gets its own build/test commands here when it is created. Don't invent commands for services that don't exist.

## Commands
catalog-service (run from services/catalog-service; Windows: mvnw.cmd):
- Build + all tests: `./mvnw verify` (tests need Docker running: Testcontainers PostgreSQL)
- Tests only: `./mvnw test`; one class: `./mvnw test -Dtest=ClassName`
- Run locally: `docker compose -f infra/compose.yaml up -d` (from repo root), `./dev-token.sh` once (signing key and token), then `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`
- API interfaces/models are generated from src/main/resources/openapi/catalog-api.yaml into target/ on every build; never edit or commit them.
- Schema: Flyway migrations in src/main/resources/db/migration; Hibernate only validates (ADR 0004).

legacy-catalog (run from services/legacy-catalog; Windows: mvnw.cmd):
- Build + all tests: `./mvnw verify` (needs Docker, like catalog-service)
- Run locally: `docker compose up -d --wait`, set `LEGACY_ADMIN_PASSWORD` (12+ characters), then
  `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`

catalog-ai (run from services/catalog-ai):
- Build + all tests: `./mvnw verify` (needs Docker; Claude is faked: no credentials, no cost); one class: `./mvnw test -Dtest=ClassName`
- Its local database: `docker compose up -d --wait` (ADR 0012).
- Run for free with fake servers, or with the real Claude: services/catalog-ai/README.md. Real Claude calls cost money: ask first.
- The build also generates clients from catalog-service's catalog-api.yaml and search-indexer's search-api.yaml, so a
  breaking change in either fails this build.

search-indexer (run from services/search-indexer; Windows: mvnw.cmd):
- Build + all tests: `./mvnw verify` (needs Docker: Testcontainers Kafka and OpenSearch)
- Run locally: `docker compose -f infra/compose.yaml up -d` (from repo root), then `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`
- Message classes are generated from catalog-service's catalog-events.yaml, so a breaking change there fails this build.
- After changing products-index.json or ProductDocument, raise `search-indexer.generation`: that rebuilds the index (ADR 0014).

web/bff (run from web/bff; needs Node 26):
- Install: `npm ci`. Types, lint and all tests: `npm run verify` (fake catalog-service: no Docker, no token);
  one file: `npx vitest run test/app.test.ts`
- Run locally: start catalog-service, `./dev-token.sh` once, then `npm run dev`. Sample products: `npm run seed`
- Types are generated from its own spec and catalog-service's on every build, into src/generated/; never edit or commit them.

web/storefront (run from web/storefront; needs Node 26):
- Install: `npm ci`. Types, lint, all tests and production build: `npm run verify` (fake BFF)
- Run locally: start catalog-service and web/bff, then `npm run dev` (http://127.0.0.1:5173)
- Types are generated from web/bff's spec, so a breaking change there fails this build.

web/admin-bff and web/admin (run from their folders; need Node 26):
- Install: `npm ci`. Everything: `npm run verify` (fake servers: no Docker, no token)
- Run locally: start catalog-service, then in web/admin-bff `./dev-token.sh` once and `npm run dev` with `ADMIN_PASSWORD`
  set (12+ characters), then in web/admin `npm run dev` (http://127.0.0.1:5174)
- web/admin's types come from web/admin-bff's spec, which refers to catalog-service's. Breaking changes fail these builds.

web/staging (run from web/staging; needs Docker; Windows: Git Bash): production builds of all of web/ and catalog-service
- `./staging.sh up`, then `seed` and `check` (tests it from the outside); `down` keeps the data. For this machine only.
- A new setting of one of these services also belongs in web/staging/compose.yaml.

## Stack (planned; each service is independent, no shared build)
- services/catalog-service, services/catalog-ai, services/search-indexer: Java 21, Spring Boot, Maven via the wrapper, one POM per service (ADR 0002)
- services/pricing-availability: .NET 10 minimal API
- services/legacy-catalog: Java 21, Spring Boot, Thymeleaf, JdbcTemplate, Maven (ADR 0008)
- web/bff, web/admin-bff: Node 26, TypeScript, Fastify, npm (ADR 0015, 0016)
- web/storefront, web/admin: React, TypeScript, Vite, React Router, npm (ADR 0013)

## Conventions
- Architecturally significant changes need a new ADR in docs/adr/ (NNNN-title.md, Nygard format).
  Accepted ADRs are immutable; supersede them, don't edit them.
- Flyway migrations are append-only once applied; fix forward with a new migration.
- Access control (ADR 0007): every operation in the spec lists one scope (`catalog:read`, `catalog:write` or
  `catalog:admin`) and SecurityConfig enforces it. ApiSecurityTests compares the two.
- web/bff is public and has no login (ADR 0016): it returns only `active` products and variants, field by field, and its
  catalog token never leaves the server.
- web/admin-bff needs a staff login and takes changes only from its own site (ADR 0015). It passes on only the operations
  in its spec. Never give web/bff a token that can write.
- legacy-catalog is messy on purpose (ADR 0008): don't "fix" a quirk listed in its README, and don't copy its patterns
  elsewhere. It is exempt from spec-first, layering, Flyway and access tokens, not from security, privacy or CI rules.
- Product changes are published through an outbox (ADR 0011): every write to a product or variant calls
  `ProductOutbox.changed` in the same transaction. ProductOutboxTests checks every write operation in the spec.
  Message format: src/main/resources/openapi/catalog-events.yaml. Within v1 only add optional fields.
- Product attributes: typed column if frequently queried, otherwise JSONB validated against the attribute registry.
- Logging: never log request bodies, parameters or attribute values. catalog-service's logback-spring.xml masks
  PII patterns and DB value details as a backstop (LogMasker, LogMaskingTests).
- .claude/hooks/protect_files.py blocks edits to committed migrations and target/, and asks before editing an
  Accepted ADR. Test after changing it: `python -m unittest discover -s .claude/hooks` (from repo root).
- MCP server `catalog-db` (.mcp.json) queries the local catalog database as the SELECT-only role `catalog_readonly`.
  It needs `catalog-db` running. Keep it read-only: schema changes go through Flyway. Setup: infra/README.md.
- `main` is PR-only: work on a branch, open a PR, squash-merge once the required checks pass. Nobody can bypass this.
- Security scans (.github/workflows/security.yml): CodeQL and dependency review on PRs; Dependabot proposes updates.
  Dismiss a CodeQL alert only with a written reason. A new service must be added to both and to .github/dependabot.yml.
- DAST (.github/workflows/dast.yml): OWASP ZAP scans a throwaway catalog-service weekly and on demand; never on PRs.
  Run it locally: services/catalog-service/README.md. A new API operation needs seed data in dast/prepare.py, or the
  scan fails. Test the scripts: `python -m unittest discover -s services/catalog-service/dast` (from repo root).
- AI review (.github/workflows/ai-review.yml) comments on PRs with the catalog-reviewer rules and never blocks. Keep its
  split: Claude gets no shell and no write token; a separate job posts the comment through .github/scripts/render_review.py.
- CI (.github/workflows/ci.yml, ADR 0006): pin actions to a full commit SHA with the version in a comment; read-only
  token unless a job needs more; no path filters on required jobs. .github/scripts/check_migrations.py fails any change
  to an existing migration. Test it: `python -m unittest discover -s .github/scripts` (from repo root).
- Before committing a service change, run the catalog-reviewer subagent (.claude/agents/) and fix its blocking findings.
- .claude/settings.json is shared, committed policy. Personal overrides go in .claude/settings.local.json (gitignored).

## Parallel work
Several sessions can work at the same time, one service each, in its own worktree (`claude --worktree <service>`).
- Change only your own service's folder. If you need a change in another service, tell the user instead of making it.
- Shared files (CLAUDE.md, README.md, .github/, .claude/, infra/compose.yaml, docs/ai-sdlc-journal.md): ask first, and
  keep the change small.
- Reserved ADR numbers: 0008 legacy-catalog, 0009 pricing-availability, 0010 catalog-ai. For any other ADR, ask the
  user for a number.
- Every service gets its own local ports. Taken: 8080 (catalog-service), 5432 (its database), 9092 (Kafka),
  8081 (legacy-catalog), 5433 (its database), 8082 (catalog-ai), 5434 (its database),
  8083 (search-indexer), 9200 (OpenSearch), 8090 (web/bff), 8091 (web/admin-bff), 5173 (web/storefront),
  5174 (web/admin) and 8443 (web/staging).
- Before opening a PR, and after another one merges, merge `origin/main` into your branch and rerun the tests.

## Never
- Never use real company names, brands, logos, product copy or images. Synthetic or public data only.
- Never read, print or commit .env files or secrets.
- Never force-push or rewrite history on main.
- Never log, store or use real PII (names, emails, phone numbers, addresses); test data is synthetic, and user input is masked before logging.
- Never add a dependency or a new service without saying so first.
