# 8. Keep legacy-catalog messy in design, but not insecure

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

The strangler-fig migration needs a system to migrate away from. `legacy-catalog` plays that part: a monolith that renders pages, holds prices and stock, and has the design problems that make such migrations hard.

That conflicts with rules the other services follow. A clean legacy system would teach nothing, but one without any rules would put vulnerable code in a public repository and train everyone to ignore warnings.

The options considered:

- **Follow all the ADRs.** The result would be a second `catalog-service`, with nothing to migrate.
- **Exempt it from everything.** SQL injection and missing access control are realistic, but ADR 0006 blocks vulnerable code, and the migration doesn't need them.
- **Exempt it from design rules only.** The mess is in the structure and the data. Security, privacy and build rules stay.

Three more choices depend on this one:

- **Access control.** ADR 0007's tokens suit services calling services. These are pages that people open in a browser.
- **Schema.** Flyway is what the new services use. Older systems often have one hand-kept script.
- **Database.** It could share `catalog-service`'s database, but then the migration would start with both systems already coupled.

## Decision

We will build `legacy-catalog` as one Java 21 / Spring Boot / Maven module (ADR 0002) with Thymeleaf pages, `JdbcTemplate`, and two read-only JSON endpoints that the BFF can route later.

**It is exempt from:**

- **Spec-first APIs (ADR 0003).** Characterization tests describe its behavior instead.
- **Layering, transaction and data-modeling conventions.** SQL and business rules sit in controllers, rules are duplicated and disagree, and one wide table holds products, sizes, prices and stock. ADRs 0004 and 0005 only cover `catalog-service`.
- **Flyway.** `schema.sql` and `data.sql` run at startup and can be edited in place.
- **Access tokens (ADR 0007).** See below.

**It is not exempt from:**

- **Secure code:** bound SQL parameters, escaped output, CSRF protection, no known-vulnerable libraries.
- **Privacy:** synthetic data only, no PII, and no user input in logs.
- **CI and security gates (ADR 0006).**

**Access control:** reading active products is public. Everything under `/admin` needs a login with one account, whose password comes from `LEGACY_ADMIN_PASSWORD`. The service doesn't start without it. Every path that isn't listed is refused.

**Database:** its own PostgreSQL, used by all of the monolith's modules and by no other service.

**Every deliberate quirk is listed in the service's README and pinned by a test.** Anything else that looks wrong is a bug.

## Consequences

- The migration has real problems to solve: inconsistent values, near-duplicates, sizes stored as separate products, and two answers to "what does it cost?".
- The tests record what the old system does, not what it should do. A migrated route can be compared with them, and each difference becomes a decision.
- Reviewers, human and AI, need to know the exemptions. `CLAUDE.md` and the `catalog-reviewer` rules have to name them, or the deliberate mess gets reported or "fixed".
- The exemptions apply to this service only. Code moved out of it has to meet the normal rules.
- One shared account means no record of who changed what. That's acceptable for a local stand-in, not for a shared environment.
- There is no schema history. Changing a table that already exists means recreating the local database.
- Dependencies: Spring Boot's Web MVC, Thymeleaf, JDBC and Security starters with their test starters, the PostgreSQL driver, and Testcontainers. Only Thymeleaf is new to the repository.
