# 5. Lock the product row for invariants that span a product and its variants

- **Status:** Accepted
- **Date:** 2026-12-11

## Context

ADR 0004 gives every entity a `@Version` column. Writes are checked against the client's `If-Match` value and then against the version again when Hibernate flushes. That protects a single row from lost updates.

Some catalog invariants span several rows (docs/catalog-domain-model.md, "Invariants"):

- An `active` product has at least one `active` variant.
- An `active` variant never belongs to a `draft` or `discontinued` product.
- A `discontinued` product gets no new variants.

Version checks don't protect these. For example, two requests discontinue the two active variants of an active product at the same time. Each one reads "two active variants", passes the last-active-variant check, and updates a different row, so both version checks pass. The product ends up active with no active variant. A test that runs exactly this race failed 5 out of 5 times without a lock.

The options considered:

- **SERIALIZABLE isolation** for these transactions. Correct, but every caller has to be ready to retry serialization failures, and those failures would surface as errors unrelated to the request.
- **Bumping the product's version on every variant write**, so concurrent variant writes conflict on the product row. That changes the product's `ETag` whenever a variant changes, which makes clients re-read the product for unrelated edits.
- **A pessimistic lock on the product row**, taken before checking or changing anything that spans the product and its variants.
- **Database constraints or triggers.** "At least one active variant" can't be expressed as a CHECK constraint. A trigger would move business rules into SQL, away from the service's validation and its problem responses.

## Decision

Every write that changes a product's lifecycle, or creates, updates, deletes or transitions any of its variants, first loads the product with `SELECT ... FOR UPDATE`. In code that's `ProductRepository.findByIdForUpdate` (`@Lock(PESSIMISTIC_WRITE)`; Hibernate issues `FOR NO KEY UPDATE`). The check and the change then run while holding that lock, in one transaction.

- `@Version` and `If-Match` stay as they are. They still detect lost updates on each row, and the lock doesn't replace them.
- Product updates that don't touch variants (name, attributes) take the same lock too, so there is one rule: "writes in a product's family lock the product".
- Reads never lock.
- The lock lives only for the duration of one request's transaction. No lock is held between requests.

## Consequences

- The cross-row invariants hold under concurrent requests, and a regression test (`ProductApiTests.concurrentDiscontinuesKeepOneVariantActive`) fails if the lock is removed.
- Writes to the same product's family run one after another. Products have few variants and rare concurrent admin edits, so the contention is negligible. Writes to different products don't block each other.
- `FOR NO KEY UPDATE` doesn't block inserting rows that reference the product (variant foreign keys only take `FOR KEY SHARE`), so the lock doesn't add foreign-key deadlocks of its own.
- The lock is a convention in service code. A new write path that forgets it would reintroduce the race. Lab 2's reviewer subagent should check that variant and lifecycle writes go through `findByIdForUpdate`.
- If lock waits ever show up in monitoring, revisit this with a new ADR, for example in favor of SERIALIZABLE with retries.
