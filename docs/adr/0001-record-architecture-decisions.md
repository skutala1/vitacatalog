# 1. Record architecture decisions

- **Status:** Accepted
- **Date:** 2026-12-10

## Context

VitaCatalog is a multi-service, polyglot codebase (Java, .NET, TypeScript) built with heavy AI assistance. Code shows *what* was built but not *why*. Without a durable record, the reasons behind decisions get lost: about trade-offs, rejected alternatives and constraints. Both human reviewers and AI coding assistants then re-open settled questions or quietly undo deliberate choices.

## Decision

We will record architecturally significant decisions as lightweight Architecture Decision Records (ADRs), in the format described by Michael Nygard.

- ADRs live in `docs/adr/` and are numbered sequentially: `NNNN-short-title.md`.
- Each ADR has a Status, a Date, and three sections: Context, Decision, Consequences.
- Once an ADR is accepted it is not edited. A change of direction gets a new ADR that marks the old one as *Superseded by NNNN*.

## Consequences

- Decisions can be reviewed and traced, and new contributors can learn the reasoning, not only the result.
- AI assistants can be pointed at `docs/adr/` as authoritative context, which reduces drift from agreed designs.
- Writing an ADR takes a small amount of effort for each significant decision. Trivial choices don't need one.
