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
