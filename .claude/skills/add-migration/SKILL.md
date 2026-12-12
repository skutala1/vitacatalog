---
name: add-migration
description: Add a Flyway migration to catalog-service safely. Use for any database schema change - a new table, column, index or constraint, a data backfill, or fixing an earlier migration.
---

# Add a Flyway migration

Paths are relative to `services/catalog-service`.

1. **Never edit a committed migration,** not even a comment: Flyway checksums the whole file. Fix forward. A hook blocks
   the edit tools; don't work around it through the shell.
2. **Check the rules.** Read the relevant part of `docs/catalog-domain-model.md` (repo root). For a product attribute:
   a typed column if it is frequently queried, otherwise no migration at all (JSONB plus the attribute registry).
3. **Create the file.** List `src/main/resources/db/migration`, take the next free number:
   `V<n>__<snake_case_description>.sql`. Follow V1's style, and name every constraint explicitly.
4. **Make it safe on a table that already has rows.**
   - A new `NOT NULL` column needs a default, or add it nullable, backfill, then set `NOT NULL`.
   - A new constraint must hold for existing rows: backfill first.
   - Dropping or renaming something the running version still uses takes two releases: add and migrate, then remove.
     Ask the user before any destructive change (`DROP`, `DELETE`, a narrower type).
5. **Update the Java side.** Match the entity to the column (Hibernate only validates, ADR 0004). If a client can violate
   a new constraint, validate it in the service and map the constraint name in `ProblemHandler.CONSTRAINT_PROBLEMS`;
   an unmapped constraint becomes a 500.
6. **Test** in `SchemaMigrationTests`:
   - Update the latest-version assertion (`migrationV1IsApplied` expects exactly one version) and its name.
   - Add one accepted and one rejected case per new constraint (`assertRejected`).
   - These tests start from an empty database, so they don't exercise a backfill. If there is one, test it by applying
     the previous version, inserting rows, then migrating.
7. **Prove the tests can fail.** Remove the new constraint from the still uncommitted migration, see the test fail,
   restore it.
8. **Finish.** Run `./mvnw verify` (needs Docker), then the `catalog-reviewer` subagent. Report results and ask before
   committing. Once committed, the file is frozen.
