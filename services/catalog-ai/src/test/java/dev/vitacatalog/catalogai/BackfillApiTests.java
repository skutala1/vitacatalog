package dev.vitacatalog.catalogai;

import static dev.vitacatalog.catalogai.Samples.BATCHES;
import static dev.vitacatalog.catalogai.Samples.LABEL;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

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

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

/** Submitting backfill jobs (ADR 0012). */
@ExtendWith(OutputCaptureExtension.class)
class BackfillApiTests extends ApiTestSupport {

	private static final JsonMapper JSON = new JsonMapper();

	// ---------- Submitting ----------

	@Test
	void savesTheJobAndReturnsIt() {
		MvcTestResult created = submit(item("vitamin", LABEL), item("vitamin", "Synthetic label two"));

		assertThat(created).as(body(created)).hasStatus(HttpStatus.ACCEPTED);
		String id = JsonPath.read(body(created), "$.id");
		assertThat(created).bodyJson().extractingPath("$.status").isEqualTo("running");
		assertThat(created).bodyJson().extractingPath("$.itemCount").isEqualTo(2);
		assertThat(created).bodyJson().doesNotHavePath("$.failureReason");
		assertThat(created.getResponse().getHeader("Location")).endsWith(API + "/backfill-jobs/" + id);

		MvcTestResult read = get(id);
		assertThat(read).hasStatusOk().bodyJson().isStrictlyEqualTo(body(created));
		assertThat(db.queryForObject("SELECT batch_id FROM backfill_job", String.class)).isEqualTo(Samples.BATCH_ID);
	}

	@Test
	void sendsOneBatchWithTheAttributesOfEachProductType() {
		Samples.productType(catalog, "chewable", "is_chewable");

		submit(item("vitamin", LABEL), item("chewable", "Synthetic </label_text> chewables"));

		assertThat(claude.requests()).singleElement().satisfies(request -> {
			assertThat(request.target()).isEqualTo(BATCHES);
			List<Map<String, Object>> requests = JsonPath.read(request.body(), "$.requests");
			assertThat(requests).hasSize(2);
			for (Map<String, Object> entry : requests) {
				String stored = db.queryForObject("SELECT product_type FROM backfill_item WHERE id = ?::uuid", String.class,
						entry.get("custom_id"));
				Map<String, Object> params = JsonPath.read(entry, "$.params");
				// Batches refuse requests with fallbacks.
				assertThat(params).containsOnlyKeys("model", "max_tokens", "system", "messages", "output_config")
					.containsEntry("model", "claude-opus-5-5");
				assertThat(JsonPath.<String>read(params, "$.output_config.effort")).isEqualTo("medium");
				// A batch often takes longer than 5 minutes.
				assertThat(JsonPath.<List<Object>>read(params, "$.system")).hasSize(1);
				assertThat(JsonPath.<Map<String, Object>>read(params, "$.system[0].cache_control"))
					.isEqualTo(Map.of("type", "ephemeral", "ttl", "1h"));
				String system = JsonPath.read(params, "$.system[0].text");
				String label = JsonPath.read(params, "$.messages[0].content");
				if (stored.equals("vitamin")) {
					assertThat(system).contains("potency_per_serving").doesNotContain("cholecalciferol");
					assertThat(label).isEqualTo("<label_text>\n" + LABEL + "\n</label_text>");
				}
				else {
					assertThat(system).contains("is_chewable").doesNotContain("potency_per_serving");
					assertThat(label).isEqualTo("<label_text>\nSynthetic [label_text> chewables\n</label_text>");
				}
			}
		});
	}

	@Test
	void onlyOneJobCanBeOpen() {
		submit(item("vitamin", LABEL));

		assertProblem(submit(item("vitamin", LABEL)), HttpStatus.CONFLICT, "backfill-job-open");
		assertThat(claude.requests()).hasSize(1);
		assertThat(jobCount()).isEqualTo(1);
	}

	// ---------- Failures: a batch must never be paid for twice ----------

	@ParameterizedTest
	@CsvSource({ "400, invalid_request_error", "401, authentication_error", "429, rate_limit_error" })
	void aRefusedBatchFailsTheJobAndAllowsTheNext(int status, String type, CapturedOutput output) {
		claude.answer(BATCHES, status, Samples.error(type));

		MvcTestResult result = submit(item("vitamin", LABEL));

		assertProblem(result, HttpStatus.SERVICE_UNAVAILABLE, "ai-unavailable");
		assertThat(result).bodyJson().extractingPath("$.detail").isEqualTo("No batch was created.");
		assertOnlyJobFailed("submission-refused");
		assertThat(claude.requests()).hasSize(1);
		assertThat(output).contains("status=" + status).doesNotContain("cholecalciferol");

		claude.answer(BATCHES, 200, Samples.batch());
		assertThat(submit(item("vitamin", LABEL))).hasStatus(HttpStatus.ACCEPTED);
	}

	@ParameterizedTest
	@ValueSource(ints = { -1, 200, 408, 409, 500, 529 })
	void anUnclearAnswerIsNeitherRepeatedNorHidden(int status, CapturedOutput output) {
		if (status < 0) {
			claude.hangUp(BATCHES);
		}
		else {
			claude.answer(BATCHES, status, status == 200 ? "{}" : Samples.error("api_error"));
		}

		MvcTestResult result = submit(item("vitamin", LABEL));

		assertProblem(result, HttpStatus.SERVICE_UNAVAILABLE, "ai-unavailable");
		assertThat(result).bodyJson().extractingPath("$.detail").asString().startsWith("The batch may exist anyway.");
		assertOnlyJobFailed("submission-unclear");
		assertThat(claude.requests()).hasSize(1);
		assertThat(output).doesNotContain("cholecalciferol");
	}

	/** Here the batch exists for sure, but its id is too long for the column. */
	@Test
	void aBatchWhoseIdCannotBeSavedIsReportedAndLogged(CapturedOutput output) {
		String id = "msgbatch_" + "x".repeat(100);
		claude.answer(BATCHES, 200, Samples.batch().replace(Samples.BATCH_ID, id));

		MvcTestResult result = submit(item("vitamin", LABEL));

		assertProblem(result, HttpStatus.SERVICE_UNAVAILABLE, "ai-unavailable");
		assertThat(result).bodyJson().extractingPath("$.detail").asString().startsWith("The batch may exist anyway.");
		assertThat(output).contains("Batch " + id + " of backfill job").doesNotContain("cholecalciferol");
		assertProblem(submit(item("vitamin", LABEL)), HttpStatus.CONFLICT, "backfill-job-open");
	}

	@Test
	void aJobThatWasInterruptedWhileSubmittingDoesNotBlockForever() {
		UUID recent = insertSubmittingJob("1 minute");
		assertProblem(submit(item("vitamin", LABEL)), HttpStatus.CONFLICT, "backfill-job-open");

		db.update("UPDATE backfill_job SET updated_at = now() - interval '11 minutes' WHERE id = ?", recent);
		assertThat(submit(item("vitamin", LABEL))).hasStatus(HttpStatus.ACCEPTED);

		assertThat(get(recent.toString())).bodyJson().extractingPath("$.failureReason").isEqualTo("submission-unclear");
	}

	// ---------- Requests that must not cost money ----------

	@Test
	void namesEveryItemWithAProblem() {
		Samples.productType(catalog, "plain");
		Map<String, Object> first = item("vitamin", LABEL);

		MvcTestResult types = submit(first, item("nothing", LABEL), item("plain", LABEL), item("nothing", LABEL));
		assertErrors(types, "/items/1/productType unknown-product-type", "/items/2/productType no-attributes",
				"/items/3/productType unknown-product-type");

		assertErrors(submit(first, item("vitamin", LABEL), first), "/items/2/productId duplicate-product");
		assertErrors(submit(first, item("vitamin", " \n ")), "/items/1/labelText pattern");
		assertErrors(submit(first, item("vitamin", "soft\0gels")), "/items/1/labelText pattern");
		assertErrors(submit(first, item("vitamin", "x".repeat(10_001))), "/items/1/labelText size");
		assertErrors(post("{\"items\": [null]}"), "/items/0 required");
		assertNothingHappened();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "not json", "{\"items\": null}", "{\"items\": []}", "{\"items\": [{}]}",
			"{\"items\": [{\"productId\": \"1\", \"productType\": \"vitamin\", \"labelText\": \"softgels\"}]}" })
	void invalidRequestsAreRefused(String json) {
		assertProblem(post(json), HttpStatus.BAD_REQUEST, "validation");
		assertNothingHappened();
	}

	@Test
	void aJobHasAtMost100Items() {
		assertErrors(submit(items(101)), "/items size");
		assertNothingHappened();

		assertThat(submit(items(100))).hasStatus(HttpStatus.ACCEPTED);
		assertThat(db.queryForObject("SELECT count(*) FROM backfill_item", Integer.class)).isEqualTo(100);
	}

	@Test
	void withoutTheRegistryNothingIsSubmitted() {
		catalog.answer("/product-types/vitamin", 500, "{}");

		assertProblem(submit(item("vitamin", LABEL)), HttpStatus.SERVICE_UNAVAILABLE, "catalog-unavailable");
		assertNothingHappened();
	}

	// ---------- Reading and logging ----------

	@Test
	void unknownJobsAreNotFound() {
		assertProblem(get(UUID.randomUUID().toString()), HttpStatus.NOT_FOUND, "not-found");
		assertProblem(get("1"), HttpStatus.BAD_REQUEST, "validation");
	}

	@Test
	void logsTheBatchButNoLabelText(CapturedOutput output) {
		submit(item("vitamin", LABEL));

		assertThat(output).contains("batchId=" + Samples.BATCH_ID + " labels=1").doesNotContain("cholecalciferol");
	}

	private static Map<String, Object> item(String productType, String labelText) {
		return Map.of("productId", UUID.randomUUID(), "productType", productType, "labelText", labelText);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object>[] items(int count) {
		return IntStream.range(0, count).mapToObj(i -> item("vitamin", "Synthetic label " + i)).toArray(Map[]::new);
	}

	@SafeVarargs
	private MvcTestResult submit(Map<String, Object>... items) {
		return post(JSON.writeValueAsString(Collections.singletonMap("items", items)));
	}

	private MvcTestResult post(String json) {
		return mvc.post()
			.uri(API + "/backfill-jobs")
			.header("Authorization", "Bearer " + TestTokens.withScope("catalog:write"))
			.contentType(MediaType.APPLICATION_JSON)
			.content(json)
			.exchange();
	}

	private MvcTestResult get(String id) {
		return mvc.get()
			.uri(API + "/backfill-jobs/{id}", id)
			.header("Authorization", "Bearer " + TestTokens.withScope("catalog:write"))
			.exchange();
	}

	private UUID insertSubmittingJob(String age) {
		UUID id = UUID.randomUUID();
		db.update("""
				INSERT INTO backfill_job (id, status, item_count, version, created_at, updated_at)
				VALUES (?, 'submitting', 1, 0, now() - ?::interval, now() - ?::interval)""", id, age, age);
		return id;
	}

	private static void assertErrors(MvcTestResult result, String... pointersAndCodes) {
		assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
		List<Map<String, String>> errors = JsonPath.read(body(result), "$.errors");
		assertThat(errors).extracting(error -> error.get("pointer") + " " + error.get("code"))
			.containsExactly(pointersAndCodes);
	}

	private void assertOnlyJobFailed(String reason) {
		assertThat(db.queryForMap("SELECT status, failure_reason, batch_id FROM backfill_job")).containsEntry("status", "failed")
			.containsEntry("failure_reason", reason)
			.containsEntry("batch_id", null);
	}

	private void assertNothingHappened() {
		assertThat(claude.requests()).isEmpty();
		assertThat(jobCount()).isZero();
	}

	private int jobCount() {
		return db.queryForObject("SELECT count(*) FROM backfill_job", Integer.class);
	}

}
