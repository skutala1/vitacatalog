package dev.vitacatalog.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import dev.vitacatalog.search.ProductIndex.Change;

/**
 * What catalog-ai gets as sources for a question (ADR 0017). The index is shared between tests, so each test uses
 * made-up words that no other test's products contain.
 */
@ExtendWith(OutputCaptureExtension.class)
class QuestionSourcesApiTests extends IndexerTestSupport {

	private static final String VARIANT = "01a270cf-0000-7000-8000-000000000001";

	@Autowired
	MockMvcTester mvc;

	@Autowired
	ProductIndex index;

	private final String word = word();

	private final String other = word();

	@BeforeEach
	void indexIsServed() {
		await().atMost(Duration.ofSeconds(60))
			.ignoreExceptions()
			.untilAsserted(() -> assertThat(index.servedGeneration()).hasValue(1));
	}

	@Test
	void theProductComesWithUpToFourOthersThatShareAWord() throws Exception {
		String asked = store(document("asked", "Magnesium Tablet", "For the " + word));
		for (int i = 0; i < 6; i++) {
			store(document("same-word-" + i, "Zinc", "Also " + word));
		}
		store(document("no-word", "Iron", "Nothing in common"));

		MvcTestResult result = sources(asked, "Is there a " + word + " alternative?");

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(slug(result, "$.product.slug")).isEqualTo("asked");
		List<String> related = JsonPath.read(body(result), "$.related[*].slug");
		assertThat(related).hasSize(4).allMatch(s -> s.startsWith("same-word-"));
	}

	@Test
	void productsWithMoreWordsOfTheQuestionComeFirst() throws Exception {
		String asked = store(document("asked", "Asked", "Synthetic"));
		store(document("one-word", "Plain", word), document("both-words", "Plain", word + " and " + other),
				// A long description: without the boost for the name, the short "one-word" would come first.
				document("in-the-name", other, "A long synthetic text about something else entirely, so that the word "
						+ "in the name is all that can lift this product above the others in the list"));

		List<String> related = JsonPath.read(body(sources(asked, word + " " + other)), "$.related[*].slug");

		assertThat(related).containsExactlyInAnyOrder("both-words", "in-the-name", "one-word");
		// Two words beat one, and a word in the name beats one in the description.
		assertThat(related.indexOf("both-words")).isLessThan(related.indexOf("one-word"));
		assertThat(related.indexOf("in-the-name")).isLessThan(related.indexOf("one-word"));
	}

	@Test
	void theWholeProductIsReturnedAsInASearch() throws Exception {
		String asked = store(document("asked", "Asked", "Synthetic " + word));

		assertThat(sources(asked, word)).bodyJson().isStrictlyEqualTo("""
				{"product":{"id":"%s","slug":"asked","name":"Asked","description":"Synthetic %s","brand":"Vitacat Basics",
				  "productType":"vitamin","form":"tablet","dietaryTags":["vegan"],
				  "variants":[{"id":"%s","sku":"VC-1","packQuantity":10,"packUnit":"count"}]},"related":[]}"""
			.formatted(asked, word, VARIANT));
	}

	@Test
	void aQuestionOfCommonWordsFindsNoOtherProducts() throws Exception {
		String asked = store(document("asked", "Asked", "Synthetic"));

		// Only English stop words, which the analyzer drops.
		MvcTestResult result = sources(asked, "Is this it?");

		assertThat(slug(result, "$.product.slug")).isEqualTo("asked");
		assertThat((List<?>) JsonPath.read(body(result), "$.related")).isEmpty();
	}

	@Test
	void aProductThatIsNotActiveIsNotFound() throws Exception {
		String id = newId();
		send(id, product(id, word, "active"));
		await().atMost(Duration.ofSeconds(60))
			.untilAsserted(() -> assertThat(sources(id, "question")).hasStatus(HttpStatus.OK));
		// Attributes stay out of the index (ADR 0014), so they can't reach an answer either.
		assertThat(body(sources(id, "question"))).doesNotContain("hidden-value");

		send(id, product(id, word, "discontinued"));

		await().atMost(Duration.ofSeconds(60))
			.untilAsserted(() -> assertNotFound(sources(id, "question")));
	}

	@Test
	void anUnknownProductIsNotFound() {
		assertNotFound(sources(newId(), "question"));
	}

	@Test
	void theQuestionIsRequiredAndHasALimit() throws Exception {
		String asked = store(document("asked", "Asked", "Synthetic"));

		assertThat(sources(asked, "x".repeat(300))).hasStatus(HttpStatus.OK);
		assertInvalid(sources(asked, "x".repeat(301)), "/q", "size");
		assertInvalid(sources(asked, ""), "/q", "size");
		MvcTestResult missing = mvc.get()
			.uri("/api/v1/products/{id}/question-sources", asked)
			.header("Authorization", "Bearer " + TestTokens.read())
			.exchange();
		assertThat(missing).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(missing).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation");
	}

	@Test
	void aProductIdThatIsNotAUuidIsRefusedWithoutRepeatingIt() throws Exception {
		MvcTestResult result = sources("synthetic-secret", "question");

		assertInvalid(result, "/productId", "type-mismatch");
		assertThat(body(result)).doesNotContain("synthetic-secret");
	}

	@Test
	void theQuestionIsNotLogged(CapturedOutput output) throws Exception {
		String asked = store(document("asked", "Asked", "Synthetic"));

		assertThat(sources(asked, "synthetic-secret question")).hasStatus(HttpStatus.OK);
		assertThat(sources(newId(), "synthetic-secret question")).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(output.getAll()).doesNotContain("synthetic-secret");
	}

	/** Lower-case letters only, so that the analyzer keeps it as one word. */
	private static String word() {
		var random = ThreadLocalRandom.current();
		var word = new StringBuilder("q");
		for (int i = 0; i < 11; i++) {
			word.append((char) ('a' + random.nextInt(26)));
		}
		return word.toString();
	}

	private static ProductDocument document(String slug, String name, String description) {
		return new ProductDocument(slug, name, "Vitacat Basics", description, "vitamin", "tablet", List.of("vegan"),
				List.of(new ProductDocument.Variant(VARIANT, "VC-1", BigDecimal.TEN, "count")));
	}

	/** @return the ID of the last product */
	private String store(ProductDocument... products) throws Exception {
		String id = null;
		for (ProductDocument product : products) {
			id = newId();
			assertThat(index.apply(List.of(new Change(id, 1, Optional.of(product))))).isEmpty();
		}
		client.indices().refresh(r -> r.index(index.name()));
		return id;
	}

	private MvcTestResult sources(String productId, String question) {
		return mvc.get()
			.uri("/api/v1/products/{id}/question-sources", productId)
			.param("q", question)
			.header("Authorization", "Bearer " + TestTokens.read())
			.exchange();
	}

	private static String body(MvcTestResult result) throws Exception {
		return result.getResponse().getContentAsString();
	}

	private static String slug(MvcTestResult result, String path) throws Exception {
		assertThat(result).hasStatus(HttpStatus.OK);
		return JsonPath.read(body(result), path);
	}

	private static void assertNotFound(MvcTestResult result) {
		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/not-found");
	}

	private static void assertInvalid(MvcTestResult result, String pointer, String code) {
		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation");
		assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").asString().startsWith(pointer);
		assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo(code);
	}

}
