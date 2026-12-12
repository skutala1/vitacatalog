---
name: new-adr
description: Write a new Architecture Decision Record in docs/adr/, or supersede an existing one. Use when a change is architecturally significant (new service, datastore, framework, protocol, cross-cutting convention) or when the user wants to record or reverse a decision.
---

# Write an ADR

1. **Is it needed?** Yes if it is costly to reverse, affects several components, or sets a convention. Trivial choices
   don't need one (ADR 0001); say so instead of writing it.
2. **Read the existing ADRs** that touch the topic. If the decision contradicts an accepted one, it supersedes it.
3. **Settle the decision with the user.** Give the real options and a recommendation. Don't invent reasons, measurements
   or alternatives nobody considered. If the user picks another option, record the choice and its risks fairly.
4. **Create `docs/adr/NNNN-short-title.md`** with the next number (lower-case, hyphens):

   ```markdown
   # N. Title as a short imperative phrase

   - **Status:** Proposed
   - **Date:** YYYY-MM-DD

   ## Context

   The problem, the constraints, and the options considered with why each was rejected.

   ## Decision

   We will ...

   ## Consequences

   - Good and bad results, what gets harder, and how the decision is enforced (test, hook, reviewer rule).
   ```

   Keep it to about a page. ADR 0005 is a good example.
5. **Accept it.** Show it to the user. Set the status to `Accepted` only once they agree; after that it is immutable.
6. **If it supersedes another,** add `- **Supersedes:** NNNN` to the new one, and in the old one change only the status
   line to `Superseded by NNNN`. The hook asks for confirmation on that edit: expected. Never touch its other text.
7. **Keep enforcement in step.** If the decision adds or changes a convention, propose matching updates to `CLAUDE.md`,
   `.claude/agents/catalog-reviewer.md` and any affected skill.
8. Ask before committing.
