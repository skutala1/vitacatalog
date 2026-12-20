package dev.vitacatalog.catalogai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import tools.jackson.databind.json.JsonMapper;

/**
 * Shoppers' questions (ADR 0017). search-indexer and Claude are fake servers, so these tests are free. They show what
 * the service does with an answer, not how good Claude's answers are.
 */
@ExtendWith(OutputCaptureExtension.class)
class ProductQuestionApiTests extends ApiTestSupport {

	private static final JsonMapper JSON = new JsonMapper();

	private static final String PRODUCT = "01a270cf-0000-7000-8000-00000000000a";

	private static final String RELATED = "01a270cf-0000-7000-8000-00000000000b";

	private static final String SOURCES = "/products/" + PRODUCT + "/question-sources";

	private static final String QUESTION = "Is this vegan, synthetic-question?";

	@BeforeEach
	void sources() {
		search.answer(SOURCES, 200, """
				{"product": %s, "related": [%s]}""".formatted(
				product(PRODUCT, "d3-softgels", "D3 Softgels", "Synthetic description.", "\"vegan\""),
				product(RELATED, "d3-drops", "D3 Drops", null, "")));
	}

	@Test
	void onlyCitedTextIsAnsweredWithItsSources() {
		claude.answer(Samples.MESSAGES, 200, message("end_turn",
				text("Yes. ", List.of()),
				text("It is vegan.", List.of(citation(0, "Dietary tags: vegan"))),
				text(" I recommend it. ", List.of()),
				text("D3 Drops come in 30 ml.", List.of(citation(1, "Pack sizes: 30 ml")))));

		MvcTestResult result = ask(PRODUCT, QUESTION);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().isStrictlyEqualTo("""
				{"outcome": "answered", "answer": "It is vegan. D3 Drops come in 30 ml.",
				 "citations": [
				   {"productId": "%s", "slug": "d3-softgels", "name": "D3 Softgels", "quote": "Dietary tags: vegan"},
				   {"productId": "%s", "slug": "d3-drops", "name": "D3 Drops", "quote": "Pack sizes: 30 ml"}]}"""
			.formatted(PRODUCT, RELATED));
	}

	@Test
	void theProductsAreSentAsCitableSearchResultsAndTheQuestionComesLast() {
		claude.answer(Samples.MESSAGES, 200, message("end_turn", text("[[NOT_IN_SOURCES]]", List.of())));

		assertThat(ask(PRODUCT, QUESTION)).hasStatus(HttpStatus.OK);

		assertThat(claude.requests()).singleElement().satisfies(request -> {
			Map<String, Object> body = JsonPath.read(request.body(), "$");
			assertThat(JsonPath.<String>read(body, "$.model")).isEqualTo("claude-opus-5-5");
			assertThat(JsonPath.<Integer>read(body, "$.max_tokens")).isEqualTo(400);
			assertThat(JsonPath.<String>read(body, "$.output_config.effort")).isEqualTo("low");
			assertThat(JsonPath.<Map<String, Object>>read(body, "$.output_config")).doesNotContainKey("format");
			assertThat(JsonPath.<Object>read(body, "$.fallbacks")).isEqualTo("default");
			String system = JsonPath.read(body, "$.system");
			assertThat(system).contains("[[ASK_A_PROFESSIONAL]]", "[[OFF_TOPIC]]", "[[NOT_IN_SOURCES]]", "pregnancy")
				.doesNotContain("synthetic-question");

			assertThat(JsonPath.<List<String>>read(body, "$.messages[*].role")).containsExactly("user");
			List<Map<String, Object>> blocks = JsonPath.read(body, "$.messages[0].content");
			assertThat(blocks).extracting(block -> block.get("type"))
				.containsExactly("search_result", "search_result", "text");
			assertThat(JsonPath.<String>read(body, "$.messages[0].content[0].source")).isEqualTo("/products/d3-softgels");
			assertThat(JsonPath.<String>read(body, "$.messages[0].content[0].title")).isEqualTo("D3 Softgels");
			assertThat(JsonPath.<Boolean>read(body, "$.messages[0].content[0].citations.enabled")).isTrue();
			assertThat(JsonPath.<List<String>>read(body, "$.messages[0].content[0].content[*].text")).containsExactly(
					"Name: D3 Softgels", "Brand: Vitacat Basics", "Product type: vitamin", "Form: softgel",
					"Dietary tags: vegan", "Pack sizes: 60 count, 30 ml", "Description: Synthetic description.");
			// No description, no dietary tags.
			assertThat(JsonPath.<List<String>>read(body, "$.messages[0].content[1].content[*].text"))
				.contains("Dietary tags: none")
				.noneMatch(fact -> fact.startsWith("Description"));
			assertThat(JsonPath.<String>read(body, "$.messages[0].content[2].text")).isEqualTo("Question: " + QUESTION);
		});
	}

	@Test
	void theSourcesAreAskedForWithTheSearchToken() {
		claude.answer(Samples.MESSAGES, 200, message("end_turn", text("[[NOT_IN_SOURCES]]", List.of())));

		assertThat(ask(PRODUCT, QUESTION)).hasStatus(HttpStatus.OK);

		assertThat(search.requests()).singleElement().satisfies(request -> {
			assertThat(request.method()).isEqualTo("GET");
			assertThat(request.target()).startsWith(SOURCES + "?q=").contains("synthetic-question");
			assertThat(request.headers().getFirst("Authorization")).isEqualTo("Bearer synthetic-search-token");
		});
	}

	@ParameterizedTest
	@CsvSource({
			"[[ASK_A_PROFESSIONAL]], ask-a-professional, We can't answer questions about health or medicines. Please ask a pharmacist or doctor.",
			"[[OFF_TOPIC]], off-topic, We can only answer questions about the products in this shop.",
			"[[NOT_IN_SOURCES]], not-in-sources, The product information doesn't answer this question." })
	void aMarkerGetsOurFixedTextEvenNextToCitedText(String marker, String outcome, String fixedText) {
		claude.answer(Samples.MESSAGES, 200, message("end_turn", text("It is vegan. ", List.of(citation(0, "vegan"))),
				text(marker, List.of())));

		MvcTestResult result = ask(PRODUCT, QUESTION);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.outcome").isEqualTo(outcome);
		// Nothing of Claude's text, cited or not, comes with it.
		assertThat(result).bodyJson().extractingPath("$.answer").isEqualTo(fixedText);
		assertThat(result).bodyJson().extractingPath("$.citations").asArray().isEmpty();
	}

	@Test
	void theStrictestMarkerWins() {
		claude.answer(Samples.MESSAGES, 200,
				message("end_turn", text("[[NOT_IN_SOURCES]] [[OFF_TOPIC]] [[ASK_A_PROFESSIONAL]]", List.of())));

		assertThat(ask(PRODUCT, QUESTION)).bodyJson().extractingPath("$.outcome").isEqualTo("ask-a-professional");
	}

	@Test
	void anAnswerWithoutCitationsIsNotAnAnswer() {
		claude.answer(Samples.MESSAGES, 200, message("end_turn", text("Take two a day for better sleep.", List.of())));

		MvcTestResult result = ask(PRODUCT, QUESTION);

		assertThat(result).bodyJson().extractingPath("$.outcome").isEqualTo("not-in-sources");
		assertThat(body(result)).doesNotContain("sleep");
	}

	@Test
	void aCitationOfAProductThatWasNotSentDoesNotCount() {
		claude.answer(Samples.MESSAGES, 200,
				message("end_turn", text("Another product is cheaper.", List.of(citation(2, "Name: Something")))));

		assertThat(ask(PRODUCT, QUESTION)).bodyJson().extractingPath("$.outcome").isEqualTo("not-in-sources");
	}

	@Test
	void aRefusalByTheSafetyClassifiersIsNotAnAnswer() {
		claude.answer(Samples.MESSAGES, 200, message("refusal", text("", List.of())));

		MvcTestResult result = ask(PRODUCT, QUESTION);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.outcome").isEqualTo("not-in-sources");
	}

	@Test
	void anAnswerThatWasCutOffIsUnusable() {
		claude.answer(Samples.MESSAGES, 200, message("max_tokens", text("It is", List.of(citation(0, "vegan")))));

		assertProblem(ask(PRODUCT, QUESTION), HttpStatus.BAD_GATEWAY, "ai-answer-unusable");
	}

	@Test
	void aProductThatIsNotInTheIndexIsNotFoundAndClaudeIsNotAsked() {
		search.reset();

		assertProblem(ask(PRODUCT, QUESTION), HttpStatus.NOT_FOUND, "not-found");
		assertThat(claude.requests()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void withoutTheSearchThereIsNoAnswer(boolean hangUp) {
		if (hangUp) {
			search.hangUp(SOURCES);
		}
		else {
			search.answer(SOURCES, 500, "{}");
		}

		assertProblem(ask(PRODUCT, QUESTION), HttpStatus.SERVICE_UNAVAILABLE, "search-unavailable");
		assertThat(claude.requests()).isEmpty();
	}

	@Test
	void withoutClaudeThereIsNoAnswer() {
		claude.answer(Samples.MESSAGES, 529, "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"x\"}}");

		assertProblem(ask(PRODUCT, QUESTION), HttpStatus.SERVICE_UNAVAILABLE, "ai-unavailable");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{\"productId\":\"" + PRODUCT + "\",\"question\":\"   \"}| /question",
			"{\"productId\":\"" + PRODUCT + "\"}| /question",
			"{\"question\":\"Vegan?\"}| /productId",
			"{\"productId\":\"synthetic-secret\",\"question\":\"Vegan?\"}| ''" })
	void invalidQuestionsAreRefusedWithoutAskingAnyone(String json, String pointer) {
		MvcTestResult result = post(json);

		assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
		if (!pointer.isEmpty()) {
			assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo(pointer);
		}
		assertThat(body(result)).doesNotContain("synthetic-secret");
		assertThat(search.requests()).isEmpty();
		assertThat(claude.requests()).isEmpty();
	}

	@Test
	void aQuestionHasALimit() {
		claude.answer(Samples.MESSAGES, 200, message("end_turn", text("[[NOT_IN_SOURCES]]", List.of())));

		assertThat(ask(PRODUCT, "x".repeat(300))).hasStatus(HttpStatus.OK);
		assertProblem(ask(PRODUCT, "x".repeat(301)), HttpStatus.BAD_REQUEST, "validation");
	}

	/** Every way it can go wrong, too: the messages of HTTP clients and the SDK can quote the request. */
	@ParameterizedTest
	@ValueSource(strings = { "search-hangs-up", "claude-overloaded", "claude-cut-off", "claude-unreadable" })
	void neitherQuestionNorAnswerIsLoggedWhenItFails(String failure, CapturedOutput output) {
		switch (failure) {
			case "search-hangs-up" -> search.hangUp(SOURCES);
			case "claude-overloaded" -> claude.answer(Samples.MESSAGES, 529,
					"{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"synthetic-answer\"}}");
			case "claude-cut-off" -> claude.answer(Samples.MESSAGES, 200,
					message("max_tokens", text("It is synthetic-answer", List.of(citation(0, "synthetic-quote")))));
			default -> claude.answer(Samples.MESSAGES, 200, "{\"content\": \"synthetic-answer\"}");
		}

		assertThat(ask(PRODUCT, QUESTION).getResponse().getStatus()).isIn(502, 503);
		assertThat(output.getAll()).doesNotContain("synthetic-question", "synthetic-answer", "synthetic-quote");
	}

	@Test
	void neitherQuestionNorAnswerIsLogged(CapturedOutput output) {
		claude.answer(Samples.MESSAGES, 200,
				message("end_turn", text("It is synthetic-answer.", List.of(citation(0, "synthetic-quote")))));

		assertThat(ask(PRODUCT, QUESTION)).hasStatus(HttpStatus.OK);
		search.answer(SOURCES, 500, "{}");
		assertThat(ask(PRODUCT, QUESTION)).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);

		assertThat(output.getAll()).doesNotContain("synthetic-question", "synthetic-answer", "synthetic-quote")
			.contains("outcome=ANSWERED citations=1");
	}

	private static String product(String id, String slug, String name, String description, String tags) {
		return """
				{"id": "%s", "slug": "%s", "name": "%s", "brand": "Vitacat Basics", "productType": "vitamin",
				 "form": "softgel", "dietaryTags": [%s], "description": %s,
				 "variants": [
				   {"id": "01a270cf-0000-7000-8000-000000000001", "sku": "VC-60", "packQuantity": 60, "packUnit": "count"},
				   {"id": "01a270cf-0000-7000-8000-000000000002", "sku": "VC-30", "packQuantity": 30.0, "packUnit": "ml"}]}"""
			.formatted(id, slug, name, tags, description == null ? "null" : "\"" + description + "\"");
	}

	@SafeVarargs
	private static String message(String stopReason, Map<String, Object>... texts) {
		List<Object> content = new ArrayList<>();
		content.add(Map.of("type", "thinking", "thinking", "", "signature", "synthetic"));
		content.addAll(List.of(texts));
		return JSON.writeValueAsString(Map.of("id", "msg_synthetic", "type", "message", "role", "assistant", "model",
				"claude-opus-5-5", "stop_reason", stopReason, "content", content, "usage",
				Map.of("input_tokens", 900, "output_tokens", 80)));
	}

	private static Map<String, Object> text(String text, List<Map<String, Object>> citations) {
		return citations.isEmpty() ? Map.of("type", "text", "text", text)
				: Map.of("type", "text", "text", text, "citations", citations);
	}

	private static Map<String, Object> citation(int source, String quote) {
		return Map.of("type", "search_result_location", "cited_text", quote, "source", "/products/synthetic",
				"title", "Synthetic", "search_result_index", source, "start_block_index", 0, "end_block_index", 0);
	}

	private MvcTestResult ask(String productId, String question) {
		return post(JSON.writeValueAsString(Map.of("productId", productId, "question", question)));
	}

	private MvcTestResult post(String json) {
		return mvc.post()
			.uri(API + "/product-questions")
			.header("Authorization", "Bearer " + TestTokens.withScope("catalog:read"))
			.contentType(MediaType.APPLICATION_JSON)
			.content(json)
			.exchange();
	}

}
