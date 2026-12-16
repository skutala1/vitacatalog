package dev.vitacatalog.catalogai;

import static dev.vitacatalog.catalogai.Samples.BATCHES;
import static dev.vitacatalog.catalogai.Samples.BATCH_ID;
import static dev.vitacatalog.catalogai.Samples.LABEL;
import static dev.vitacatalog.catalogai.Samples.finding;
import static dev.vitacatalog.catalogai.Samples.findings;
import static dev.vitacatalog.catalogai.Samples.message;
import static dev.vitacatalog.catalogai.Samples.succeeded;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.jayway.jsonpath.JsonPath;

import dev.vitacatalog.catalogai.backfill.CollectorRunner;

import tools.jackson.databind.json.JsonMapper;

/** Collecting the results of a backfill job and deciding about them (ADR 0012). */
@Import(CollectorRunner.class)
@ExtendWith(OutputCaptureExtension.class)
class BackfillResultsApiTests extends ApiTestSupport {

	private static final JsonMapper JSON = new JsonMapper();

	private static final String RESULTS = BATCHES + "/" + BATCH_ID + "/results";

	@Autowired
	private CollectorRunner collector;

	// ---------- Collecting ----------

	@Test
	void nothingIsSavedWhileTheBatchIsRunning() {
		claude.answer(BATCHES + "/" + BATCH_ID, 200, Samples.batch());
		String job = submit(LABEL);

		collector.run();

		assertStatus(job, "running");
		assertThat(outcomes(job)).containsExactly("waiting");
		assertThat(claude.requests()).noneMatch(request -> request.target().equals(RESULTS));
	}

	@Test
	void savesCheckedSuggestionsForTheRightProduct() {
		Samples.endBatch(claude, label -> succeeded(label.contains("chewables")
				? findings(finding("is_chewable", "true", "chewables"), finding("warnings", "[\"a\",\"b\"]", "chewables"))
				: findings(finding("potency_per_serving", "0.05", "0.05 mg cholecalciferol"),
						finding("flavor", "\"chocolate\"", "softgels"), finding("servings", "120", "not in the label"))));
		String job = submit(LABEL, "Synthetic chewables");

		collector.run();

		assertStatus(job, "completed");
		assertThat(body(results(job))).satisfies(json -> {
			assertThat(outcomes(job)).containsExactly("read", "read");
			Map<String, Object> first = entry(json, LABEL);
			assertThat(first).containsEntry("model", "claude-opus-5-5").containsEntry("productType", "vitamin");
			assertThat(JsonPath.<List<Object>>read(first, "$.suggestions[*]['attributeCode','level','value','quote','status']"))
				.containsExactly(Map.of("attributeCode", "potency_per_serving", "level", "product", "value", 0.05, "quote",
						"0.05 mg cholecalciferol", "status", "pending"));
			assertThat(JsonPath.<List<Object>>read(first, "$.rejected")).containsExactly(
					Map.of("attributeCode", "flavor", "reason", "not-allowed-value"),
					Map.of("attributeCode", "servings", "reason", "quote-not-in-label"));
			assertThat(JsonPath.<List<Object>>read(entry(json, "Synthetic chewables"), "$.suggestions[*].value"))
				.containsExactly(true, List.of("a", "b"));
		});
		assertThat(catalog.requests()).allMatch(request -> request.method().equals("GET"));
	}

	@Test
	void everyLabelGetsAnOutcome() {
		Samples.endBatch(claude, label -> switch (label.replaceAll("(?s).*label-(\\w+).*", "$1")) {
			case "declined" -> succeeded(message("refusal", ""));
			case "cut" -> succeeded(message("max_tokens", "{\"findings\":[{\"attributeCode\":\"fla"));
			case "text" -> succeeded(message("end_turn", "I found no values."));
			case "code" -> succeeded(findings(finding("any text", "1", "label")));
			case "empty" -> succeeded("{}");
			case "errored" -> "{\"type\":\"errored\",\"error\":" + Samples.error("invalid_request_error") + "}";
			case "expired" -> "{\"type\":\"expired\"}";
			case "canceled" -> "{\"type\":\"canceled\"}";
			case "missing" -> null;
			default -> succeeded(findings());
		});
		List<String> labels = List.of("label-declined", "label-cut", "label-text", "label-code", "label-empty", "label-errored",
				"label-expired", "label-canceled", "label-missing", "label-nothing");
		String job = submit(labels.toArray(String[]::new));

		collector.run();

		assertStatus(job, "completed");
		String json = body(results(job));
		assertThat(labels).extracting(label -> entry(json, label).get("outcome"))
			.containsExactly("declined", "unusable-answer", "unusable-answer", "unusable-answer",
					"unusable-answer", "error", "expired",
					"canceled", "error", "read");
		assertThat(JsonPath.<List<Object>>read(json, "$.items[*].suggestions[*]")).isEmpty();
	}

	/** PostgreSQL can't store NUL in JSON. */
	@Test
	void anAnswerThatCannotBeStoredDoesNotBlockTheOthers(CapturedOutput output) {
		Samples.endBatch(claude, label -> succeeded(findings(finding("warnings",
				label.contains("bad") ? "[\"secretvalue\\u0000\"]" : "[\"fine\"]", "Synthetic"))));
		String job = submit("Synthetic bad", "Synthetic good");

		collector.run();

		assertStatus(job, "completed");
		String json = body(results(job));
		assertThat(entry(json, "Synthetic bad")).containsEntry("outcome", "unusable-answer");
		assertThat(entry(json, "Synthetic good")).containsEntry("outcome", "read");
		assertThat(output).contains("can't be used").doesNotContain("secretvalue");
	}

	@Test
	void attributesThatDisappearedMeanwhileAreRejected() {
		Samples.endBatch(claude, label -> succeeded(findings(finding("servings", "120", "120 softgels"))));
		String job = submit(LABEL);
		Samples.productType(catalog, "vitamin", "flavor");

		collector.run();

		assertThat(JsonPath.<List<String>>read(body(results(job)), "$.items[0].rejected[*].reason"))
			.containsExactly("unknown-attribute");
	}

	@Test
	void collectsOnlyOnce() {
		Samples.endBatch(claude, label -> succeeded(findings(finding("servings", "120", "120 softgels"))));
		String job = submit(LABEL);
		collector.run();
		String before = body(results(job));
		int calls = claude.requests().size();

		collector.run();

		assertThat(body(results(job))).isEqualTo(before);
		assertThat(claude.requests()).hasSize(calls);
		assertThat(submit(LABEL)).as("the next job").isNotEqualTo(job);
	}

	@RepeatedTest(5)
	void twoInstancesCanCollectAtTheSameTime() throws Exception {
		Samples.endBatch(claude, label -> succeeded(findings(finding("warnings", "[\"a\"]", "Synthetic"))));
		String job = submit("Synthetic label one", "Synthetic label two", "Synthetic label three");

		try (var threads = Executors.newFixedThreadPool(2)) {
			Callable<Object> run = Executors.callable(collector::run);
			threads.invokeAll(List.of(run, run));
		}
		// Either instance may have stopped at a label that the other one saved. The next run finishes the job.
		collector.run();

		assertStatus(job, "completed");
		assertThat(outcomes(job)).containsExactly("read", "read", "read");
		assertThat(db.queryForObject("SELECT count(*) FROM backfill_suggestion", Integer.class)).isEqualTo(3);
	}

	// ---------- Failures while collecting ----------

	@Test
	void continuesWhereItStopped() {
		Samples.productType(catalog, "broken", "flavor");
		Samples.endBatch(claude, label -> succeeded(findings()));
		String job = submit(Map.of("vitamin", LABEL, "broken", "Synthetic label two"));
		catalog.answer("/product-types/broken", 500, "{}");

		collector.run();
		assertStatus(job, "running");

		Samples.productType(catalog, "broken", "flavor");
		collector.run();
		assertStatus(job, "completed");
		assertThat(outcomes(job)).containsExactly("read", "read");
		assertThat(db.queryForObject("SELECT count(*) FROM backfill_result", Integer.class)).isEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "/results" })
	void triesAgainLaterButNotForever(String path, CapturedOutput output) {
		String job = submit(LABEL);
		Samples.endBatch(claude, label -> succeeded(findings()));
		for (int status : List.of(401, 429, 500)) {
			claude.answer(BATCHES + "/" + BATCH_ID + path, status, Samples.error("api_error"));
			collector.run();
			assertStatus(job, "running");
		}
		claude.hangUp(BATCHES + "/" + BATCH_ID + path);
		collector.run();
		assertStatus(job, "running");

		db.update("UPDATE backfill_job SET updated_at = now() - interval '8 days'");
		collector.run();

		assertStatus(job, "failed");
		assertThat(get("/backfill-jobs/" + job)).bodyJson().extractingPath("$.failureReason").isEqualTo("results-unavailable");
		assertThat(output).contains("Batch: " + BATCH_ID).doesNotContain("cholecalciferol");
	}

	@Test
	void aBatchThatNeverEndsDoesNotBlockForever() {
		claude.answer(BATCHES + "/" + BATCH_ID, 200, Samples.batch());
		String job = submit(LABEL);
		db.update("UPDATE backfill_job SET updated_at = now() - interval '8 days'");

		collector.run();

		assertStatus(job, "failed");
	}

	@Test
	void aBatchThatClaudeDoesNotHaveFailsTheJobAtOnce() {
		String job = submit(LABEL);
		claude.answer(BATCHES + "/" + BATCH_ID, 404, Samples.error("not_found_error"));

		collector.run();

		assertStatus(job, "failed");
		assertThat(outcomes(job)).containsExactly("waiting");
	}

	// ---------- Deciding ----------

	@Test
	void aDecisionIsFinalAndChangesNothingElse() {
		String suggestion = collectedSuggestion();
		int catalogCalls = catalog.requests().size();

		MvcTestResult accepted = decide(suggestion, "accepted");
		assertThat(accepted).hasStatusOk().bodyJson().extractingPath("$.status").isEqualTo("accepted");
		assertThat(accepted).bodyJson().extractingPath("$.value").isEqualTo(120);
		assertThat(accepted).bodyJson().hasPathSatisfying("$.decidedAt", time -> assertThat(time).isNotNull());

		assertThat(decide(suggestion, "accepted")).hasStatusOk().bodyJson().isStrictlyEqualTo(body(accepted));
		assertProblem(decide(suggestion, "rejected"), HttpStatus.CONFLICT, "already-decided");
		assertThat(db.queryForObject("SELECT status FROM backfill_suggestion", String.class)).isEqualTo("accepted");
		assertThat(catalog.requests()).as("never writes to the catalog").hasSize(catalogCalls);
	}

	@Test
	void aSuggestionCanBeRejected() {
		assertThat(decide(collectedSuggestion(), "rejected")).hasStatusOk()
			.bodyJson()
			.extractingPath("$.status")
			.isEqualTo("rejected");
	}

	@RepeatedTest(5)
	void ofTwoDecisionsAtTheSameTimeOneWins() throws Exception {
		String suggestion = collectedSuggestion();
		List<Integer> statuses = new ArrayList<>();
		try (var threads = Executors.newFixedThreadPool(2)) {
			List<Callable<Integer>> both = List.of(() -> decide(suggestion, "accepted").getResponse().getStatus(),
					() -> decide(suggestion, "rejected").getResponse().getStatus());
			for (var future : threads.invokeAll(both)) {
				statuses.add(future.get());
			}
		}
		assertThat(statuses).containsExactlyInAnyOrder(200, 409);
	}

	@RepeatedTest(5)
	void theSameDecisionTwiceAtTheSameTimeIsFine() throws Exception {
		String suggestion = collectedSuggestion();
		try (var threads = Executors.newFixedThreadPool(2)) {
			Callable<Integer> accept = () -> decide(suggestion, "accepted").getResponse().getStatus();
			for (var future : threads.invokeAll(List.of(accept, accept))) {
				assertThat(future.get()).isEqualTo(200);
			}
		}
	}

	@Test
	void invalidDecisionsAreRefused() {
		String suggestion = collectedSuggestion();

		for (String json : List.of("{}", "{\"decision\": null}", "{\"decision\": \"pending\"}", "not json")) {
			assertProblem(put(suggestion, json), HttpStatus.BAD_REQUEST, "validation");
		}
		assertProblem(decide(UUID.randomUUID().toString(), "accepted"), HttpStatus.NOT_FOUND, "not-found");
		assertProblem(decide("1", "accepted"), HttpStatus.BAD_REQUEST, "validation");
		assertProblem(get("/backfill-jobs/" + UUID.randomUUID() + "/results"), HttpStatus.NOT_FOUND, "not-found");
	}

	@Test
	void logsCountsButNoContent(CapturedOutput output) {
		decide(collectedSuggestion(), "accepted");

		assertThat(output).contains("inputTokens=40 cacheWriteTokens=1100 cacheReadTokens=60 outputTokens=300", "is completed: saved 1 results")
			.doesNotContain("cholecalciferol", "120 softgels");
	}

	// ---------- Helpers ----------

	private String collectedSuggestion() {
		Samples.endBatch(claude, label -> succeeded(findings(finding("servings", "120", "120 softgels"))));
		String job = submit(LABEL);
		collector.run();
		return JsonPath.read(body(results(job)), "$.items[0].suggestions[0].id");
	}

	private String submit(String... labels) {
		return submitItems(List.of(labels).stream().map(label -> item("vitamin", label)).toList());
	}

	private String submit(Map<String, String> labelByType) {
		return submitItems(labelByType.entrySet().stream().map(entry -> item(entry.getKey(), entry.getValue())).toList());
	}

	private String submitItems(List<Map<String, Object>> items) {
		MvcTestResult result = mvc.post()
			.uri(API + "/backfill-jobs")
			.header("Authorization", "Bearer " + TestTokens.withScope("catalog:write"))
			.contentType(MediaType.APPLICATION_JSON)
			.content(JSON.writeValueAsString(Map.of("items", items)))
			.exchange();
		assertThat(result).as(body(result)).hasStatus(HttpStatus.ACCEPTED);
		return JsonPath.read(body(result), "$.id");
	}

	private static Map<String, Object> item(String productType, String label) {
		return Map.of("productId", UUID.randomUUID(), "productType", productType, "labelText", label);
	}

	private MvcTestResult results(String job) {
		return get("/backfill-jobs/" + job + "/results");
	}

	private MvcTestResult get(String path) {
		return mvc.get()
			.uri(API + path)
			.header("Authorization", "Bearer " + TestTokens.withScope("catalog:write"))
			.exchange();
	}

	private MvcTestResult decide(String suggestion, String decision) {
		return put(suggestion, "{\"decision\": \"" + decision + "\"}");
	}

	private MvcTestResult put(String suggestion, String json) {
		return mvc.put()
			.uri(API + "/backfill-suggestions/{id}/decision", suggestion)
			.header("Authorization", "Bearer " + TestTokens.withScope("catalog:write"))
			.contentType(MediaType.APPLICATION_JSON)
			.content(json)
			.exchange();
	}

	private void assertStatus(String job, String status) {
		assertThat(get("/backfill-jobs/" + job)).bodyJson().extractingPath("$.status").isEqualTo(status);
	}

	private List<String> outcomes(String job) {
		return JsonPath.read(body(results(job)), "$.items[*].outcome");
	}

	private static Map<String, Object> entry(String json, String label) {
		return JsonPath.<List<Map<String, Object>>>read(json, "$.items[*]")
			.stream()
			.filter(item -> item.get("labelText").equals(label))
			.findFirst()
			.orElseThrow();
	}

}
