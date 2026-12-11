# 3. Design HTTP APIs spec-first with OpenAPI

- **Status:** Accepted
- **Date:** 2026-12-11

## Context

`catalog-service` exposes a REST API. Its consumers are the BFF (`web/bff`), the search indexer, `catalog-ai` and, through the BFF, the storefront and admin UIs. These are written in Java, .NET and TypeScript, so the API contract has to be readable by all of them.

There are two common ways to produce an OpenAPI description for a Spring Boot service:

- **Code-first** (for example springdoc). Write controllers and generate the spec from annotations at runtime. It's quick to start with, but the contract is whatever the code happens to do. Changes to it show up only as side effects of code changes, and the spec isn't a file anyone reviews.
- **Spec-first.** Write the OpenAPI document by hand, review it, and generate server interfaces and models from it. The contract is a reviewed file in git, and the code must conform to it.

Most of the code in this repo is written by an AI assistant. Code-first would let the assistant change the public contract without anyone noticing, for example by renaming a field, changing a status code or loosening validation. The lab plan's prompt chain (requirements → API → code → tests) also needs the API step to produce something concrete that can be reviewed.

## Decision

We will design HTTP APIs **spec-first**.

- Each service's OpenAPI document lives in the service's own source tree and is the source of truth for its HTTP contract.
- Java services generate server **interfaces and models** from the spec at build time with `openapi-generator-maven-plugin`. Hand-written controllers implement the generated interfaces. Generated code goes to `target/` and is not committed.
- The plugin isn't managed by the Spring Boot BOM, so its version is pinned explicitly in the POM.
- Any change to the public API starts as a change to the spec, which is reviewed before (or together with) the code that implements it.
- Consumers generate their clients from the same document when they're built.

## Consequences

- API changes are visible in review as diffs to one file, so an AI-written change that touches the contract can't hide inside controller code.
- If the code drifts from the spec, the build fails: a controller that no longer matches its generated interface doesn't compile.
- Every endpoint costs more up front, since the spec has to be written before the code. That suits the requirements → API → code → tests chain.
- The generator's output and options add a dependency to keep up to date. Upgrades are pinned and deliberate.
- Lab 2's reviewer subagent and Lab 3's CI can check spec changes, for example with linting or breaking-change detection, without reading Java.
