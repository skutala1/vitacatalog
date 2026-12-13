# 10. Suggest attribute values with Claude, and let a person decide

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

Supplier labels arrive as free text, and someone has to turn them into the attributes that the registry defines per product type. A language model can do most of that reading, but it can be wrong, it costs money per call, and it reads text written by third parties, which can contain instructions aimed at the model.

The options considered:

- **Write the values straight into the catalog.** The least work for staff. But a wrong strength or a missing warning on a supplement matters, and the registry's rules only catch values that are badly formed, not values that are wrong.
- **Return suggestions that a person saves.** Slower, but every value is seen before it counts.
- **Store suggestions in a database of this service, with a review queue.** Needed for large backfills. For one product at a time it adds a schema and states that nothing uses yet.

For the model, Opus 5.5 is the strongest of the three that were compared and the most expensive (roughly $0.03 per label, estimated). Sonnet 5.5 and Haiku 5.5 cost less, but there is no measurement yet that shows what quality they give up.

## Decision

`catalog-ai` will offer one operation that returns **suggestions only**. It never writes to the catalog and stores nothing.

- **The registry decides what can be suggested.** The service reads the product type and its active attribute definitions from `catalog-service` for every request, through a client generated from that service's spec (ADR 0003), and builds the JSON schema for Claude's answer from them.
- **The answer is checked in Java.** A value has to follow the registry's rules, and needs a quote that appears in the label text. Whatever fails is reported without its value.
- **Label text is untrusted.** It goes only into the user message, never into the instructions. The model has no tools, so the worst a manipulated label can do is to produce a wrong suggestion.
- **Label text is never logged**, and neither are Claude's answers. Only counts, the model and token numbers are.
- **Claude Opus 5.5 at medium effort** through the official Java SDK. Both are settings.
- **Anthropic's server-side fallback is on** (beta). If a safety classifier declines a label, another Claude model that Anthropic chooses gets a try. The response names the model that answered.
- **Access follows ADR 0007:** tokens for the audience `catalog-ai` with the scope `catalog:write`, because suggestions are only useful to callers who may change products.
- **The token for `catalog-service`** (`catalog:read`) is read from a file for every call, so that whatever issues tokens can replace it. There is no identity provider yet. Choosing one may replace this with the client credentials flow.

## Consequences

- Every value is reviewed by a person, so this doesn't scale to thousands of products. A batch backfill needs its own decision about storing and reviewing suggestions.
- A quote proves that the passage exists, not that the value follows from it. The reviewer has to compare the two.
- Tests use fake servers, so they are free and repeatable, but **they say nothing about how good the suggestions are.** That needs an evaluation with real calls before anyone relies on the results or switches to a cheaper model.
- Label text leaves our systems. Only synthetic labels are allowed now. Real supplier labels can contain contact details and need a decision about data protection first.
- Each request costs money and nothing limits how many a caller sends. The label length and the answer length are capped. Rate limits belong in the BFF or in a later decision.
- If `catalog-service` or Claude is down, so is this operation. It answers 503 and says which one.
- The registry's value rules now exist in both services. `catalog-service` has the last word when the value is saved.
- The build reads `catalog-service`'s spec from its folder, so a breaking change there fails this service's build.
- Two new dependencies: `com.anthropic:anthropic-java`, and Spring Boot's RestClient starter for the calls to `catalog-service`.
