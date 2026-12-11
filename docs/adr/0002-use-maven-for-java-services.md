# 2. Use Maven for Java services

- **Status:** Accepted
- **Date:** 2026-12-11

## Context

Two services are planned in Java 21 with Spring Boot: `catalog-service` (Lab 1) and `catalog-ai` (Labs 4, 5 and 7). They need a build tool. During Lab 0, `/init` wrote "Maven" into CLAUDE.md before anyone had decided, so that line has been provisional until now.

The realistic options are Maven and Gradle. Both are fully supported by Spring Boot, Spring Initializr, Testcontainers, Flyway and the OpenAPI generators. What matters for this repo:

- **Each service builds on its own.** CLAUDE.md says there is no shared build. Neither service needs multi-project builds, custom tasks or build logic beyond the standard plugins.
- **Most of the build files will be written by an AI assistant and reviewed by a person.** A declarative format with one conventional layout is easier to review and harder to get subtly wrong than a build script.
- **CI (Lab 3) and security scanning** (SCA in Lab 3) need a build that runs the same way on every machine.

## Decision

We will use **Maven** for all Java services.

- Each Java service has its own `pom.xml` and the Maven Wrapper (`mvnw`, `mvnw.cmd`, `.mvn/wrapper/`), committed to git. Builds use the wrapper, never a system-installed `mvn`.
- Each service inherits from `spring-boot-starter-parent`, so dependency and plugin versions come from the Spring Boot BOM. Versions are set by hand only for libraries the BOM doesn't manage.
- There is no aggregator POM across services. Each service is built and tested from its own directory.

## Consequences

- Build files are declarative and look the same in every service, so reviewing AI-written build changes means reading XML against well-known conventions instead of reading code.
- The wrapper pins the Maven version, so local builds and CI behave the same.
- Incremental builds will be slower than Gradle's, and there is no build cache. At this repo's size that cost is small. If it grows, revisit in a new ADR.
- Custom build logic is harder to write in Maven. That's acceptable, and it discourages build-time cleverness.
- CLAUDE.md's stack line is now decided, not provisional. Each service's build and test commands go into CLAUDE.md when that service is created.
