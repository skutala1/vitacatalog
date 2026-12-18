# 17. Answer shoppers' product questions from search results, with citations

- **Status:** Accepted
- **Date:** 2026-12-18

## Context

Shoppers should be able to ask a question on a product page, such as "Is this vegan?" or "Is there a smaller pack?", and get an answer that shows where it comes from. This is the first use of Claude that anyone on the internet can trigger, so three things matter more than in ADR 0010: answers must not make health claims, nothing hidden may leak, and the cost must have a ceiling.

**Where the sources come from**

- **The one product, read from `catalog-service`.** Small and exact. But the service then needs to filter drafts and inactive variants itself, as the BFF does, and it can't answer "is there a vegan alternative?".
- **Vector search (pgvector).** Finds passages by meaning. It needs an embedding model, which is another paid API, and new dependencies, for a catalog whose texts are short.
- **Keyword search in `search-indexer`'s OpenSearch index.** That index holds only active products and their active variants (ADR 0014), so nothing a shopper may not see can reach the answer. It can also find related products. But its search operation requires every word to match, which suits a search box and not a question, and it can't fetch one product by ID.

The index leaves attributes out, because the registry can't mark yet which ones are safe to show (ADR 0014). Answers can't use them either.

## Decision

We will answer questions in **`catalog-ai`**, from **sources found in `search-indexer`**, using **Claude's citations**. The storefront asks through **`web/bff`**.

- **search-indexer gets one new read-only operation** that takes a product ID and a question. It returns that product first, followed by up to 4 other active products that match any of the question's words, best match first. It has the same token rules as searching (audience `search-indexer`, scope `catalog:read`). If the product isn't in the index, the answer is 404.
- **catalog-ai offers `POST /api/v1/product-questions`** with a product ID and a question of at most 300 characters. Tokens are for the audience `catalog-ai` with the scope `catalog:read`, so the BFF still holds no token that can write (ADR 0016). catalog-ai gets its own token for search-indexer.
- **Each product is one search result block,** with each field as a separate text block and citations switched on. The answer contains only text that Claude marked as cited. The response lists each quote with the product it comes from.
- **Refusals are written by us, not by Claude.** Claude is told to answer with a fixed marker for a question about health, dosage, medicines, pregnancy or a medical condition; for one the sources don't answer; and for anything off-topic. catalog-ai turns each marker into a fixed text, such as "Please ask a pharmacist or doctor." An answer with no citation counts as "not in the product information". So does a refusal by Claude's safety classifiers.
- **The question is untrusted.** It goes into the user message, never the instructions, and the model has no tools. Product texts are written by staff, but they still go into the sources and not the instructions.
- **Structured outputs aren't used,** because the API refuses them together with citations. The markers and citations are checked in Java instead.
- **Questions and answers are never logged,** because a shopper may write about their health or give their name. Logs record the outcome, the number of citations and token counts only.
- **Claude Opus 5.5 at low effort,** with Anthropic's server-side fallback, and at most 400 output tokens. All three are settings.
- **The BFF limits questions:** per client address and in total per minute. Over the limit it answers 429 and doesn't call catalog-ai. The limits are settings, and they are kept in memory, so each BFF instance counts separately. The client address comes from the header that the gateway in front of the BFF forwards, and the BFF trusts that header only from the gateway itself. A header sent by anyone else is ignored, so it can't be used to dodge the limit.
- **The storefront** shows a question box on the product page, the answer with its quotes linked to the cited products, and the label "Answered by AI from the product information".

## Consequences

- Answers can only use what the index holds: name, brand, description, form, dietary tags and pack sizes. Questions about ingredients or strength get "not in the product information" until attributes reach the index.
- The index lags the catalog by a second or two. An answer can briefly mention a product that was just discontinued, as search results can.
- If search-indexer or Claude is down, questions get 503. The rest of the product page still works.
- Each question costs money. The rate limits, the 300-character question and the 400-token answer cap the cost per minute, not per day. A daily budget needs alerts, which don't exist yet.
- A marker that Claude doesn't use correctly gives a wrong outcome, for example an answer where a referral was expected. Only an evaluation with real calls measures this. Tests use fake servers, so they are free and say nothing about quality.
- Citations prove that a quote exists, not that the answer follows from it.
- Questions leave our systems for Anthropic. That needs a sentence in the storefront's privacy text before real shoppers use it.
- The gateway must forward the shopper's address. Until it does, all shoppers share one counter, and one person can use up the limit for everyone. The total limit still caps the cost. web/staging's gateway gets this change.
- Changes span three services and both web folders: search-indexer, catalog-ai, web/bff, web/storefront and web/staging. Each change is its own PR, in that order.
