# 6. Block merges on deterministic checks; keep AI review advisory

- **Status:** Accepted
- **Date:** 2026-12-12

## Context

Until now the repository's rules were enforced on the developer's machine: Claude Code hooks, the `catalog-reviewer` subagent and tests run by hand. These can be skipped. The hook doesn't see edits made through a shell, and nothing stops a push that breaks the build.

The code is now on GitHub, where a server can check every change. We have to decide which checks run, and which of them can block a merge.

The options considered:

- **Let the AI review block merges.** It catches design problems that tests miss. But the same change can get different answers on different runs, and text inside a pull request can try to influence it. A gate has to be repeatable.
- **Run every scan on every pull request.** Simple to explain, but a dynamic scan (DAST) has to start the service and probe it, which makes every change wait.
- **Keep the repository private.** On GitHub Free that rules out rulesets, and code scanning is unavailable on both Free and Pro. The project only holds synthetic data, so it can be public.
- **Require an approving review.** The repository has one maintainer, and GitHub doesn't let authors approve their own pull requests, so nothing could be merged.

## Decision

We will use GitHub Actions in a public repository. Changes reach `main` only through pull requests.

| Check | When | Blocks a merge |
|---|---|---|
| Build and all tests (`./mvnw verify`) | Every PR and push to `main` | Yes |
| Guardrail tests; existing Flyway migrations unchanged | Every PR and push to `main` | Yes |
| SAST (CodeQL) and dependency review (SCA) | Every PR | Yes |
| AI review with the `catalog-reviewer` rules | PRs | No, it only comments |
| DAST (OWASP ZAP against the OpenAPI spec) | Scheduled and on demand | No, findings are triaged |

- **Only deterministic checks are required.**
- **No approving review is required** while there is one maintainer. `CODEOWNERS` marks the sensitive paths but doesn't block.
- **Workflows get the least access they need:** a read-only token by default, with more granted per job. Pull request code never runs with access to secrets.
- **Actions are pinned to a full commit SHA.** A tag can be moved to different code; a commit can't.

The checks are added one at a time during Lab 3. A check becomes required once it has been shown to fail on a bad change.

## Consequences

- A broken build, a failing test or an edited migration can't be merged, however the change was made. The local hooks stay as faster, earlier feedback.
- Small changes now need a branch and a pull request, and wait for CI.
- A pull request can change the workflows and scripts that check it. With a single maintainer nothing but their own attention prevents that, so changes under `.github/` need a careful read.
- The maintainer administers the repository and can change or remove the rules. They protect against mistakes, not against the owner.
- Pinned actions don't update themselves. Dependabot will propose updates.
- Each new service adds its own required job. Required jobs can't use path filters, because a skipped required check blocks the pull request.
- When a second maintainer joins, revisit required approvals with a new ADR.
