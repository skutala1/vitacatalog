# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project
Personal reference implementation of a supplements product catalog, built to production standards.
Architecture, components and domain model: see README.md. Decisions: docs/adr/.

## Status
Only catalog-service has a build so far. Each service gets its own build/test commands
here when it is created. Don't invent commands for services that don't exist.

## Commands
catalog-service (run from services/catalog-service; Windows: mvnw.cmd):
- Build + all tests: `./mvnw verify` (tests need Docker running: Testcontainers PostgreSQL)
- Tests only: `./mvnw test`; one class: `./mvnw test -Dtest=ClassName`
- Run locally: `docker compose -f infra/compose.yaml up -d` (from repo root), `./dev-token.sh` once (signing key and token), then `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`
- API interfaces/models are generated from src/main/resources/openapi/catalog-api.yaml into target/ on every build; never edit or commit them.
- Schema: Flyway migrations in src/main/resources/db/migration; Hibernate only validates (ADR 0004).

## Stack (planned; each service is independent, no shared build)
- services/catalog-service, services/catalog-ai: Java 21, Spring Boot, Maven via the wrapper, one POM per service (ADR 0002)
- services/pricing-availability: .NET 10 minimal API
- web/*: React + TypeScript

## Conventions
- Architecturally significant changes need a new ADR in docs/adr/ (NNNN-title.md, Nygard format).
  Accepted ADRs are immutable; supersede them, don't edit them.
- Flyway migrations are append-only once applied; fix forward with a new migration.
- Access control (ADR 0007): every operation in the spec lists one scope (`catalog:read`, `catalog:write` or
  `catalog:admin`) and SecurityConfig enforces it. ApiSecurityTests compares the two.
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

## Never
- Never use real company names, brands, logos, product copy or images. Synthetic or public data only.
- Never read, print or commit .env files or secrets.
- Never force-push or rewrite history on main.
- Never log, store or use real PII (names, emails, phone numbers, addresses); test data is synthetic, and user input is masked before logging.
- Never add a dependency or a new service without saying so first.
