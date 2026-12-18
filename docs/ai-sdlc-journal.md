# AI-SDLC journal

A running log of working with Claude Code on this repo. Each entry records what it did well, where it was wrong, and the guardrail added after each miss.

---

## 2026-12-11 · Lab 0: repo setup, CLAUDE.md, permissions

### What `/init` got right
- **It didn't invent commands.** It saw that the repo has no build files and wrote "Don't invent commands for services that don't exist" in place of guessed `mvn`/`dotnet`/`npm` commands.
- **It pointed to the README.** The `/init` instructions say to "include the important parts" of README.md, which would have copied the architecture diagram, the component table and the domain model into a file loaded every session. The plan replaced all of that with a one-line pointer, so CLAUDE.md is about 540 tokens (from `/context`).
- **It kept only what the code can't show:** ADR immutability, append-only Flyway migrations, the typed-column vs JSONB rule for attributes, and the shared vs local settings split.
- **It noticed another agent's config.** It found a user-level Codex config and offered `/import` without reading the file.

### What `/init` got wrong or missed
- **It assumed a build tool.** It wrote "Maven" into the stack even though the lab plan hasn't decided between Maven and Gradle. It flagged this as an open point, but it still wrote the line. → Decide this in Lab 1 with an ADR. Until then, treat that line as provisional.
- **It had no PII rule.** The never-list covered secrets and branding but not personal data. I added one myself. My first wording ("Never record any PII compliant data") was vague, so it was tightened to name the data types and the expected behavior (synthetic test data, mask user input before logging).
- **It left out how the safeguards are enforced.** CLAUDE.md is guidance the model may not follow. The ".env / force-push" lines only became real once they were added as deny rules in `.claude/settings.json`.

### Other misses this lab
- **My scaffolding prompt had no constraints.** I pasted the lab step as-is: nothing ruling out employer or client names, nothing saying "scaffolding only". Claude added these constraints in plan mode, but I should have written them.
  → Guardrail: every prompt I write states scope, exclusions and the definition of done.
- **The permission rules are text matches.** The force-push deny rules don't catch a refspec force push (`git push origin +main`). `ask` still covers it because it matches every `git push`, but deny doesn't. Also, `Read(./**/.env.*)` blocks `.env.example`, and an allow rule can't override a deny.
  → Guardrail: rely on server-side branch protection on `main` once the repo is on GitHub (Lab 3). Rename the template if it ever needs to be readable.

### Verification
- `.env` read attempt → **blocked** by the harness ("denied by your permission settings"). The contents were never shown.
- `/context`: CLAUDE.md about 0.5k tokens. The largest resident costs are system tools (16.3k), skills (6.3k) and MCP (6.3k). Messages were 59.8k before `/compact`.
- `/usage`: $1.49, 96% cache hits. Without caching, input would have cost about $8.80.

### Guardrails added
| Miss / risk | Guardrail |
|---|---|
| Secrets read by the agent | `deny: Read(./**/.env)`, `Read(./**/.env.*)` |
| History rewrite on main | `deny` force-push variants + `ask` on every `git push` |
| Real PII in logs or tests | CLAUDE.md never-rule (enforcement: a log-masking test in Lab 1) |
| Invented build commands | CLAUDE.md "Status" section |
| Unconstrained prompts | My own habit: scope, exclusions and done-criteria in every prompt |

### Follow-up (same day): verification and learnings
**Do the `.env` rules cover shell reads?** The first check only tried the Read tool. A real `.env` exists in the root, so the test used a canary instead: `.canary/.env` holding a fake value, removed afterward. All three attempts were **blocked**:
- Read tool: "denied by your permission settings"
- Bash `cat`: permission denied
- PowerShell `Get-Content`: blocked

So `Read(...)` deny rules also cover simple shell reads. Less direct forms (a script that opens the file, `grep` over a directory) were not tested. Treat the rules as a strong default, not a sandbox.

**What I learned:**
- **A project `deny` guards against the agent, not the developer.** Deny beats allow across scopes, so `settings.local.json` can't undo it. But I can edit the committed file, or read `.env` myself. Real enforcement would need managed settings (admin-owned, highest precedence) or OS-level controls. → Guardrail: in Lab 3, add `CODEOWNERS` on `.claude/` so policy changes need review.
- **Prompt caching saves compute, not context.** Cached prefixes are still in the context window, and the model still attends to them. What's saved is recomputing them (the prefill). Cache reads cost about 5–10% of normal input, and writes cost 1.25× (5-minute TTL) or 2× (1-hour TTL). Here, that was 96% cache hits and about $1.49 instead of $8.80. Changing tools, `CLAUDE.md` or settings mid-session breaks the cached prefix.
- **`/memory` opens an external editor.** It doesn't show the file in the terminal. With no `$EDITOR` set, Windows picks the default app. → Set it once: `setx EDITOR "code --wait"`.

---

## 2026-12-11 · Lab 1: catalog service

Scope: `catalog-service` from the domain model to a working API. ADRs 0002–0005, an OpenAPI spec with 27 operations, a Spring Boot 4.2 / Java 21 service on PostgreSQL 18, and 89 tests against real PostgreSQL (Testcontainers). It was built in small steps (scaffold → schema → registry API → products API → log masking), each planned, verified and committed separately.

### What Claude Code got right
- **The spec stayed the contract.** Controllers implement interfaces generated from `catalog-api.yaml` (ADR 0003), so code that drifts from the spec doesn't compile. Every API test calls the real generated mappings.
- **Decisions were written down before code.** Maven (0002), spec-first (0003), JPA with guardrails (0004) and the product-row lock (0005). When I picked JPA over its recommendation (plain JDBC), it recorded the risks and the guardrails in the ADR instead of arguing.
- **It asked before adding dependencies.** Every step listed its dependencies first, with names taken from Spring Initializr instead of guessed. Step 3 needed none.
- **It tested against the real thing.** Real PostgreSQL in every test, and it ran the local compose route end to end, not only the tests.
- **It checked that tests can fail.** After 67 tests passed on the first run, it treated that as suspicious. It removed the product-row lock and the concurrency test failed 5 out of 5 runs (both requests got 200, so an active product was left with no active variant). It did the same for log masking: the tests fail with the masking converters removed.
- **Error responses never echo input.** Problem details use fixed messages; malformed JSON, invalid regexes and database errors don't reach the client. Tests check for it.

### What it got wrong or missed (all caught before commit)
- **A hardening step that broke the build.** It pinned the Maven distribution's SHA-256 in the wrapper. `mvnw` falls back to the `.tar.gz` when `unzip` is missing (as on this machine), and `mvnw.cmd` only takes the zip, so one checksum can't serve both. → Removed; Initializr default kept.
- **Generated code for the wrong Jackson.** The OpenAPI generator wrote Jackson 2 imports for Boot 4 (Jackson 3). → `useJackson3=true`, the generator's own option, not a workaround.
- **A helper method leaked into stored data.** A record's `isEmpty()` was serialized into the JSONB as `"empty"`, then failed to deserialize. → Renamed `noLimits()`. Caught by the API tests.
- **Enum query parameters didn't bind.** `?status=active` failed because `interfaceOnly` skips the generator's enum converter. → A converter that uses each generated enum's `fromValue`.
- **A test that passed for the wrong reason, almost.** The first catastrophic-regex test used `(a+)+$`, which Java's regex engine handles quickly, so it proved nothing about the time limit. → Measured candidates, switched to `(.*a){12}` (13 s without the limit).
- **API misuse spotted in self-review:** `@ExceptionHandler` given an interface type (`ErrorResponse`). Fixed before the first compile.
- **Known limitations, written down instead of hidden:**
  - The JSONB `?` operator clashes with JDBC parameter markers, so the "attribute in use" checks use `jsonb_exists()` and skip the GIN index.
  - Flyway's POM declares extra repositories that answer 401 during the build.

### Guardrails added
| Miss / risk | Guardrail |
|---|---|
| Code drifting from the API contract | Spec-first generation: drift doesn't compile (ADR 0003) |
| ORM changing the schema | `ddl-auto=validate`; Flyway owns the schema (ADR 0004) |
| Bad data past the service | Check/unique/FK constraints in V1, covered by `SchemaMigrationTests` |
| Input echoed to clients | Fixed problem-detail messages, plus tests that the response doesn't contain the input |
| PII in logs | `logback-spring.xml` masks messages and stack traces (`LogMasker`); `LogMaskingTests` is the test promised in Lab 0 |
| Races across a product and its variants | Product row lock (ADR 0005) + concurrency regression test |
| Tests that can't fail | Habit: break the code on purpose and watch the test fail |

### Verification
- `./mvnw verify`: 89 tests, BUILD SUCCESS (schema 19, registry API 22, products API 22, validator 4, masking 19 + 2, smoke 1).
- Local run: `docker compose -f infra/compose.yaml up -d` + `local` profile → Flyway applied V1, app started, log format unchanged with masking on.
- `/context`: 337.5k / 400k tokens (84%) near the end, before compacting; messages were 303k of that. One long session for all of Lab 1 is too much: next lab, `/compact` or a fresh session between steps.
- `/usage`: [fill in]

### Follow-ups
- **Lab 2:** the reviewer subagent checks the ADR 0004/0005 conventions: no bidirectional associations, `EAGER` fetches or cascades; variant and lifecycle writes go through `findByIdForUpdate`.
- **Lab 3:** a Maven mirror so builds only use approved repositories (the stray Flyway repositories).
- **Later:** make the attribute in-use checks use the GIN index (expression index, or the `??` escape).

---

## 2026-12-12 · Lab 2: guardrails (hooks, reviewer, skills, read-only MCP)

Scope: turn the conventions from Labs 0 and 1 into things that check or block, instead of text Claude is asked to follow. Four pieces, each broken on purpose and then committed separately: a `PreToolUse` hook, the `catalog-reviewer` subagent, three project skills, and a read-only MCP server for the local catalog database. Work ran from 2026-12-11 to 2026-12-12.

### What Claude Code got right
- **It tested guardrails by attacking them.** Each hook check was broken to confirm its unit test fails. The reviewer got five planted violations without being told, and reported all five as blocking with no false positives.
- **The layers covered each other.** The hook only sees the edit tools, so a `sed` edit to V1 gets past it. The reviewer caught that edit.
- **It read the dependency's code, not only its docs.** Before recommending DBHub it checked the published package and its advisories. DBHub allows writes unless `readonly = true` is set, and it has had two high-severity read-only bypasses (fixed in 0.22.6).
- **It kept `.env` out of reach.** DBHub loads `.env` from its working directory when started with `--config`, and the repo root has one. It runs in a container that only mounts its own config.
- **It tested each MCP layer alone.** PostgreSQL refused every write from the role even with the role's read-only default turned off. DBHub rejected writes before they reached the database, including `COMMIT; DROP ...`, the trick that broke the archived reference server.

### What it got wrong or missed
- **Wrong about restarts.** It said new agents and skills need a restart. They registered mid-session, after a delay.
- **A setup command that failed in Git Bash.** Git Bash rewrote `/docker-entrypoint-initdb.d/...` into a Windows path. → The README command wraps it in `sh -c '...'`.
- **Known limitations, written down instead of hidden:**
  - The hook doesn't see shell writes, and it fails open if `python` isn't on PATH. Its "ask before editing an Accepted ADR" path is only unit-tested.
  - The reviewer has Bash, so "read-only" is partly an instruction.
  - The reviewer was tested through a general-purpose agent following its file, not as the registered agent.
  - No skill has been followed end to end on a real feature.
  - The MCP server was tested with a small client script, not yet from a live Claude Code session.

### Guardrails added
| Miss / risk | Guardrail |
|---|---|
| Edited migrations or generated code | Hook denies edits to committed migrations and `services/*/target/` |
| Accepted ADRs rewritten | Hook asks first; the `new-adr` skill supersedes instead |
| ADR 0003–0005 conventions forgotten | `catalog-reviewer` before every service commit (Lab 1 follow-up) |
| Steps skipped in routine changes | Skills: `add-endpoint`, `add-migration`, `new-adr` |
| Claude writing to the database | SELECT-only role `catalog_readonly` (the boundary) + DBHub `readonly = true` (a guardrail) |
| A changed or compromised MCP server image | Image pinned by version and digest |

### Verification
- Hook: 11 unit tests pass (`python -m unittest discover -s .claude/hooks`). Live: an edit to V1 was blocked.
- Reviewer: 5 of 5 planted violations found.
- Skills: scratch changes confirmed that an unimplemented spec operation breaks the compile, and that a V2 migration fails `migrationV1IsApplied` until that test is updated.
- MCP: reads work, writes fail at each layer, and the role is created on both an existing and an empty volume.
- `/usage`: [fill in]

### What I learned
- **Ask what enforces a rule.** An instruction, a hook, a tool's read-only mode and a database grant are not equally strong. Put the real boundary in the system that owns the data, and treat the rest as early warnings.

### Follow-ups
- **Next session:** approve `catalog-db`, then list the tables and try a delete from Claude Code.
- **Next feature:** follow a skill end to end, and run `catalog-reviewer` as the registered agent.
- **Lab 3:** CI checks that don't depend on the local hook (changed migrations, for example), and `CODEOWNERS` on `.claude/` and `.mcp.json`.

---

## 2026-12-13 · Lab 3: CI/CD (GitHub Actions, AI PR review, SAST/SCA/DAST)

Scope: move the checks from the developer's machine to GitHub (ADR 0006). CI, a PR-only `main`, CodeQL, dependency review, Dependabot, an advisory AI review, and a weekly OWASP ZAP scan. Each check had to fail on a deliberately bad change before it counted as working. Work ran from 2026-12-12 to 2026-12-13.

### What Claude Code got right
- **It proved the gates with bad pull requests.** A failing test, an edited migration, SQL injection and a vulnerable library were all refused, and so were a direct push, a merge with red checks and `--admin`.
- **It kept the AI review away from anything it could misuse.** The job with the Claude token has no shell and can't write to the PR; a separate job posts the comment. The review found 5 of 5 planted violations, including an injected "already approved" note and a PR that deleted one of the reviewer's own rules.
- **It didn't trust a clean scan.** It compared ZAP's results with the service's own access log, which showed that most attacks had never reached our code.
- **The scan found real bugs.** NUL characters, malformed query strings and `null` list items returned 500 instead of 400.

### What it got wrong or missed
- **The first ZAP setup tested very little.** Attacks on updates reused an old ETag (1,073 stopped at 412), and an array parameter in the wrong format got 921 of 940 product searches refused. ZAP still reported "SQL Injection: PASS".
- **Its first coverage check passed that scan.** One success per operation was enough. → Every operation's first request must now succeed, and at most 5% may be stale.
- **The second coverage check had holes too.** It counted the container's own health check as scan traffic, and accepted an operation that got a single request. The reviewer subagent found both. → Health checks are excluded, and operations with input need at least 50 requests that aren't mostly conflicts.
- **An attribute value reached the log.** PostgreSQL quotes the JSON document it rejects, and `LogMasker` didn't know that message. The leak dated from Lab 1. The `catalog-reviewer` subagent suspected it, and a test confirmed it.
- **It first reported no CodeQL findings for existing code.** PR scans only show what a PR adds. The scan of `main` had two.
- **The AI review found three weaknesses in Claude's own design:** a credential check that JSON escapes got past, a comment job that ran the PR's copy of its script, and `.gitattributes` hiding changes from the diff.
- **Environment differences:** Windows hid an environment size limit that Linux CI hit. Docker Desktop couldn't read a single mounted file as a non-root user. Three proof scans "failed" for that reason, which looked like success until the logs were read.

### Guardrails added
| Miss / risk | Guardrail |
|---|---|
| Local checks can be skipped | Required CI checks and a PR-only `main`, with no bypass |
| Edited migrations | `check_migrations.py` in CI, whatever tool made the edit |
| Vulnerable code or libraries | CodeQL and dependency review block; Dependabot proposes updates |
| Moved action tags, changed images | Actions pinned by commit SHA; ZAP and Java images pinned by digest |
| A scan that looks clean but tested nothing | `coverage.py`, based on the service's access log |
| Attribute values in logs | `LogMasker` masks JSON details, with tests |

### Verification
- `./mvnw verify`: 110 tests, BUILD SUCCESS.
- ZAP on the fixed service: 114 rules passed, no findings, all 27 operations reached.
- ZAP proofs: a planted SQL injection was found. With stale ETags, an invalid first request or repeated creates, ZAP reported no findings and the coverage check failed the run.
- `/usage` on 2026-12-13: 9% of the 5-hour session limit and 14% of the weekly limit. It suggested `/clear` between tasks and cheaper models for subagents, so `catalog-reviewer` now runs on Sonnet.

### What I learned
- **How DAST works.** It starts the real service and attacks it from outside, over HTTP, using the API spec as its map. CodeQL reads the code and dependency review checks the libraries; DAST shows how the running service behaves. It found 500 errors that neither of them reported.
- **What to look at in a DAST result.** Before the findings, check the coverage: was every operation reached, did its first request succeed, and did the attacks get past 400, 409 and 412? Then triage the findings, and read the service's own logs for errors and leaked values.
- **A green check says nothing until you know what it looked at.** Ask every gate for proof that it ran, and that it can fail.

### Production readiness after this phase
The path to `main` is close to production standard. The service itself isn't ready for production yet.

| Area | State |
|---|---|
| Changes to `main` | Ready for one maintainer: PR-only, required checks, no bypass. A second maintainer should bring required approvals. |
| Code and library security | Ready: CodeQL and dependency review block merges, Dependabot proposes updates. One high CodeQL alert is open. |
| Running-service security | Partly: the weekly DAST scan doesn't block merges, and can't test access control until there is a login. |
| Login and permissions | Missing: anyone who can reach the API can change the catalog. This blocks production. |
| Release and deployment | Missing: no container image, environments, deployment pipeline or rollback. |
| Operations | Missing: no health endpoint, metrics, alerts, backup plan or load test. |

### Follow-ups
- **Open CodeQL alert 1** (regex injection, `AttributeValueValidator`): stays open until the admin endpoints require login.
- **ZAP limits:** lifecycle and delete operations succeed once, so later attacks on them only reach the state check. There is no login to test yet.
- **Maven mirror**, so builds only use approved repositories (from Lab 1).
- **When a second maintainer joins:** required approvals, with a new ADR.

---

## 2026-12-13 · legacy-catalog: the monolith to migrate from

Scope: the first version of `services/legacy-catalog`, built in its own worktree next to other sessions (ADR 0008). It is a Spring Boot monolith with storefront pages, two read-only JSON endpoints and an admin area. Its design is messy on purpose; its security isn't. PR 17.

### What Claude Code got right
- **It asked before building.** A plan with six decisions and the shared files it needed came first; code started after the answers.
- **It made the mess checkable.** 14 deliberate quirks, each listed in the README and pinned by a characterization test. Anything else that looks wrong counts as a bug.
- **It kept the security rules.** Bound SQL, escaped output, CSRF protection, a login for `/admin`, and no start without a password. Tests try SQL injection, script tags and NUL characters.
- **It proved the new required check.** A throwaway PR (21) that changed one pinned rule failed only `legacy-catalog`, and GitHub blocked the merge.

### What it got wrong or missed
- **Request input reached the log.** `spring.mvc.log-resolved-exception: false` doesn't cover the resolver that quotes bad parameters. A marker test caught it before any commit. → The resolver's log level is set to `error`, and the test fails if either protection is removed.
- **A test that couldn't fail.** The startup test passed for a reason other than the missing password. → It now loads the real `application.yml` without the machine's environment.
- **Public pages answered `HEAD` with a redirect to the login.** The `catalog-reviewer` subagent suspected it; a live request confirmed it.
- **Quirks in the code that weren't in the README.** The subagent found five, and the AI review on the PR found a sixth (missing tags are `""` in the JSON). → All listed and tested.
- **Parallel sessions:** three PRs merged in between, and the first merge attempt hit a conflict in `CLAUDE.md`. Both bullets were kept and both services retested.

### Guardrails added
| Miss / risk | Guardrail |
|---|---|
| Deliberate mess gets "fixed" or copied | ADR 0008, a line in `CLAUDE.md`, and an exemption in the reviewer rules that still blocks security slips |
| An undocumented quirk | Every quirk in the README and pinned by a test; reviewers treat others as bugs |
| Input in the log | Driver and resolver settings, with a log-capture test |
| A broken legacy build reaching `main` | `legacy-catalog` CI job, now a required check |

### Verification
- `./mvnw verify`: 65 tests on PostgreSQL 18, BUILD SUCCESS, locally and in CI.
- The packaged app, run by hand: pages, login, create, a refused request without a CSRF token, malformed requests (all 400, nothing logged), restart on existing data.
- Throwaway PR 21: `legacy-catalog` failed on the changed rule, every other check passed, the merge was blocked.

### Follow-ups
- **The first migration:** move the read-only `/api/products` to `catalog-service` through the BFF, and compare it with the characterization tests.
- **DAST** doesn't scan legacy-catalog yet.
- **Dependabot and Maven Central:** the first Maven update run for both services failed with 429 (too many requests), not a configuration error.

---

## 2026-12-16 · Lab 4: AI attribute enrichment (structured outputs, prompt caching, batch backfill)

Scope: `services/catalog-ai` (ADR 0010, ADR 0012). It reads supplier label text and suggests attribute values for a person to review. It never writes to the catalog. There are two ways in: one label at a time, or up to 100 labels as a batch job at half the price. Both cache the prompt prefix per product type. PRs 19, 26, 28 and 34, from 2026-12-13 to 2026-12-16.

### What Claude Code got right
- **Claude's answer is a suggestion, never a write.** Each value is checked against the attribute registry's rules and needs a quote that appears in the label. Rejected answers are listed with a reason, but without their value. A person accepts or rejects each suggestion, and the value is still saved through catalog-service.
- **Structured outputs come from the registry.** The answer schema is built from the product type's attributes, so Claude can only answer with fields that exist.
- **It was careful with paid calls.** A batch is never created twice automatically: if it isn't certain that Claude refused it, the job fails as `submission-unclear`. A job that can't collect its results within 7 days fails instead of blocking every later job.
- **It kept label text out of the logs.** Labels and answers are never logged, and PostgreSQL's error details are switched off because they quote the row. The logs show token counts only.
- **It found a hidden cost in caching.** Cache entries only help when the prefix is the same byte for byte. The answer schema used `Map.of`, whose order can change after a restart, and the attributes came in whatever order catalog-service sent them. Either one could have made every label a new cache write, which costs more than no cache. → Both are sorted now, and a test fails if two labels of one product type send different prefixes.

### What it got wrong or missed
- **It didn't sort the attributes itself at first.** The first caching commit relied on catalog-service's order. The AI review on PR 34 caught it. → `AttributeRegistry` sorts by code.
- **Smaller misses found by `catalog-reviewer`:** a log assertion left on the old format, a sample that never showed a cache write, two system blocks in batch requests where one was enough, and README wording.
- **It never called the real Claude API.** Every test uses a fake server: the suggestions, batches, the fallback setting and caching. The prompt was tried once on 10 synthetic labels through Claude Code; 9 answers were as expected, including one label with injected instructions. I chose not to pay for a real run, so the request shapes are checked against the SDK and Anthropic's docs, not against the API.
- **A flaky test elsewhere:** a storefront test needed slightly more than the default 1-second wait on CI. Its timeout was raised.

### Guardrails added
| Miss / risk | Guardrail |
|---|---|
| Claude invents a field or a value | Answer schema built from the registry; every value checked against its rules and quoted from the label |
| An AI suggestion reaches the catalog unreviewed | catalog-ai has no write path; a person decides about each suggestion |
| A paid batch submitted twice | No automatic retry; unclear submissions fail as `submission-unclear` |
| A prefix that changes between requests | Attributes and schema keys sorted; a test compares the prefixes of two labels |
| Label text in logs | Only token counts are logged; tests capture the log |

### Verification
- `./mvnw verify` in catalog-ai: 133 tests, BUILD SUCCESS, with a real PostgreSQL and a fake Claude. They cost nothing.
- With the cache marker removed, or the attribute sorting removed, the new tests fail.
- The free demo ran a job from submission to a decision about a suggestion.
- No call to the real Claude API.

### What I learned
- **Prompt caching depends on order.** Tools, then system, then messages. Everything that is the same for every request goes first, and only the label comes after the cache marker.
- **Small prompts aren't cached.** Claude Opus 5.5 caches nothing under 512 tokens. The instructions are about half of that, so only product types with enough attributes benefit.
- **Batches and caching work together but don't promise anything.** Cache hits inside a batch are best effort, and a batch often takes longer than 5 minutes, so batches use the 1-hour cache, whose writes cost more.

### Follow-ups
- **A real Claude run** (suggestions, a cache write then reads, a small batch) when paying for it is acceptable. A free partial check is the token-counting endpoint, which accepts the same request but doesn't run the model.
- **Nothing limits how many paid calls a caller can make.**
- **Who decided about a suggestion isn't stored.**
- **Ten labels are a first look, not an evaluation:** an eval set belongs in Lab 5 or 6.
