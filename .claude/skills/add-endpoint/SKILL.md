---
name: add-endpoint
description: Golden path for adding or changing an HTTP endpoint in catalog-service, spec first. Use when asked to add an endpoint or operation, or to change a request/response field, parameter, or status code of the catalog API.
---

# Add or change a catalog-service endpoint

Work in this order; each step relies on the one before. Paths are relative to `services/catalog-service`.
Java paths are under `src/main/java/dev/vitacatalog/catalog`.

1. **Rules.** Read the relevant part of `docs/catalog-domain-model.md` (repo root). If the request conflicts with an
   invariant or an ADR, stop and ask. If it needs an architectural decision, use the `new-adr` skill first.
2. **Spec.** Edit `src/main/resources/openapi/catalog-api.yaml`. Copy the closest existing operation: a unique
   `operationId`, one scope under `security` plus the 401 and 403 responses (ADR 0007), an existing tag, shared `components` for parameters and responses, limits on every field.
   Writes to an existing resource take `If-Match` and return an `ETag`. List every problem type it can return.
   Show the user the spec diff and call out any breaking change before implementing it.
   If `SecurityConfig` doesn't cover the path yet, add a rule: anything without one is refused.
3. **Schema, only if stored data changes.** Use the `add-migration` skill.
4. **Generate.** `./mvnw compile` regenerates the interfaces into `target/`. A new operation makes the controller fail
   to compile until it is implemented: that failure is expected. Never edit `target/`.
5. **Implement.**
   - Controller: `@Override` the generated method, delegate to the service, set the ETag. No mapping annotations, no
     logic, no `@Transactional`. `product/VariantsController.java` is the pattern.
   - Service: `@Transactional` for writes, `@Transactional(readOnly = true)` for reads. Map entities to API models here.
   - Writes in a product's family call `ProductRepository.findByIdForUpdate` (via `lockProduct`/`findForUpdate`)
     before any check, then `ETags.requireMatch` (ADR 0005). Reads never lock.
   - Errors: `ApiException` with a `ProblemType` and a fixed message. Never echo input or exception messages.
     A new `ProblemType` must also be named in the spec.
   - Never log request bodies, parameters or attribute values.
6. **Test** through HTTP in the matching `*ApiTests` class (extends `ApiTestSupport`, real PostgreSQL, synthetic data).
   Cover the success case, each problem type the operation can return, and missing and stale `If-Match` for writes.
   If the operation guards a rule across rows, add a concurrency test like `concurrentDiscontinuesKeepOneVariantActive`.
7. **Prove the tests can fail.** Break the main rule in the code, see the test fail, restore it.
8. **Finish.** Run `./mvnw verify` (needs Docker), then the `catalog-reviewer` subagent. Fix its blocking findings and
   rerun the tests if code changed. Report results and ask before committing.
