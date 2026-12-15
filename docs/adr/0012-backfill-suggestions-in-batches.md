# 12. Backfill suggestions in batches, and keep them until a person decides

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

ADR 0010 covers one label at a time and stores nothing. It left open how to handle many products at once, because that needs a decision about storing and reviewing suggestions. The answers of a batch arrive up to 24 hours later, so they have to be kept somewhere until a person has looked at them.

Neither `catalog-service` nor `legacy-catalog` stores label text. Whoever starts a backfill has to send it along.

Where to keep the suggestions:

- **In `catalog-service`,** next to the products. One database less, but unreviewed AI output would sit beside real product data, and `catalog-ai` would need write access there.
- **In a database of `catalog-ai`.** The service gets a schema and migrations to look after, but the catalog stays clean.

What accepting a suggestion does:

- **`catalog-ai` saves the value to the product.** One step, but ADR 0010 says that this service never writes to the catalog.
- **`catalog-ai` records the decision,** and the reviewer's client saves the value. Two steps, and the second can be forgotten.

## Decision

This extends ADR 0010, which stays in force for single labels and for how answers are checked.

- **Jobs.** A caller submits a job of up to 100 items, each with a product id, a product type and label text. The service answers as soon as Claude has accepted the batch, and the labels are processed in the background.
- **Anthropic's Message Batches API** processes the job at half the normal price. Most batches finish within an hour, and after 24 hours unfinished items expire.
- **`catalog-ai` gets its own PostgreSQL database.** Flyway owns the schema, and the guardrails of ADR 0004 for Spring Data JPA apply here too.
- **One job at a time,** enforced by a unique index. Together with the 100 items this limits what a backfill can cost: about $1.50 per job, from the estimate in ADR 0010.
- **Creating a batch is never repeated automatically.** If the connection breaks, the batch may exist anyway, and a second one would cost the same again. The job is marked as failed, and the caller is told to check first.
- **Answers go through the checks of ADR 0010** and wait as suggestions until a reviewer accepts or rejects each one.
- **Accepting only records the decision.** The reviewer's client saves the value through `catalog-service`, with the reviewer's own token.
- **Access:** every operation needs the scope `catalog:write`, as in ADR 0010.

## Consequences

- An accepted value may never reach the product. Nothing here notices that.
- A batch can't use the fallback model of ADR 0010. If Claude declines a label, that item fails, and the single-label operation can be used for it.
- Product ids aren't checked when a job is submitted. A wrong one shows when the reviewer's client saves the value.
- Label text is now stored, and Anthropic keeps batch results for 29 days. Only synthetic labels are allowed. How long to keep real ones belongs to the data protection decision that ADR 0010 asks for.
- The single-label operation still has no limit on how many calls a caller makes.
- New dependencies: Spring Data JPA, Flyway and the PostgreSQL driver, and Testcontainers for tests. The service no longer starts without a database, and its tests need Docker.
