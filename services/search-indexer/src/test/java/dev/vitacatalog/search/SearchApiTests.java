package dev.vitacatalog.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import dev.vitacatalog.search.ProductIndex.Change;

/** What the BFF gets for a search. Every test has its own brand, because the index is shared. */
@ExtendWith(OutputCaptureExtension.class)
class SearchApiTests extends IndexerTestSupport {

	private static final String VARIANT = "01a270cf-0000-7000-8000-000000000001";

	@Autowired
	MockMvcTester mvc;

	@Autowired
	ProductIndex index;

	private final String brand = "Brand " + newId();

	@BeforeEach
	void indexIsServed() {
		await().atMost(Duration.ofSeconds(60))
			.ignoreExceptions()
			.untilAsserted(() -> assertThat(index.servedGeneration()).hasValue(1));
	}

	@Test
	void aProductIsFoundWhileItIsActive() throws Exception {
		String id = newId();
		send(id, product(id, "First", "active").replace("Vitacat Basics", brand));

		await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(slugs("q", "first")).hasSize(1));
		assertThat(search("q", "first")).bodyJson().isStrictlyEqualTo("""
				{"items":[{"id":"%s","slug":"slug-1","name":"First","description":"Synthetic text","brand":"%s",
				  "productType":"vitamin","form":"tablet","dietaryTags":["vegan"],
				  "variants":[{"id":"%s","sku":"VC-ACTIVE","packQuantity":60,"packUnit":"count"}]}],"nextCursor":null}"""
			.formatted(id, brand, VARIANT));

		send(id, product(id, "First", "discontinued").replace("Vitacat Basics", brand));

		await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(slugs("q", "first")).isEmpty());
	}

	@ParameterizedTest
	@CsvSource({
			"magnesium, true",
			"MAGNESIUM, true",
			"tablets, true", // another form of a word in the name
			"magnesum, true", // a typo
			"magnesium evening, true", // name and description
			"evening glow, true", // description only
			"magnesium zinc, false", // one word isn't there
			"nagnesium, false", // the first letter has to be right
			"the, false", // nothing to look for
			"'!?', false",
			"zinc OR magnesium, false", // not a query language
			"magn*, false",
			"'magnesium\\\" {}', true" })
	void aTextFindsProductsWithAllItsWords(String text, boolean found) throws Exception {
		store(product("one", "Magnesium Tablet", "For the evening glow", "mineral", "tablet"));

		assertThat(slugs("q", text)).hasSize(found ? 1 : 0);
	}

	@Test
	void aWordInTheNameCountsMoreThanInTheDescription() throws Exception {
		// By word frequency alone, "a" would come first.
		store(product("a", "Mix", "Iron, iron, iron", "mineral", "tablet"),
				product("b", "Iron", "A long text about something else that makes the word rare in here", "mineral",
						"tablet"));

		assertThat(slugs("q", "iron")).containsExactly("b", "a");
	}

	@Test
	void filtersCombineWithAnd() throws Exception {
		store(product("a", "Alpha", null, "vitamin", "tablet", "vegan", "soy_free"),
				product("b", "Beta", null, "vitamin", "powder", "vegan"),
				product("c", "Gamma", null, "mineral", "tablet"));

		assertThat(slugs()).containsExactly("a", "b", "c");
		assertThat(slugs("productType", "vitamin")).containsExactly("a", "b");
		assertThat(slugs("form", "tablet")).containsExactly("a", "c");
		assertThat(slugs("productType", "vitamin", "form", "tablet")).containsExactly("a");
		assertThat(slugs("dietaryTag", "vegan")).containsExactly("a", "b");
		assertThat(slugs("dietaryTag", "vegan", "dietaryTag", "soy_free")).containsExactly("a");
		assertThat(slugs("q", "beta", "form", "tablet")).isEmpty();
		assertThat(slugs("form", "unknown")).isEmpty();
	}

	@Test
	void theBrandHasToMatchExactly() throws Exception {
		store(product("a", "Alpha", null, "vitamin", "tablet"));

		assertThat(slugs()).hasSize(1);
		assertThat(slugsOf(get("brand", brand.toLowerCase()))).isEmpty();
		assertThat(slugsOf(get("brand", "Brand"))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void pagesHoldEveryProductOnce(boolean withText) throws Exception {
		List<String> expected = IntStream.range(0, 7).mapToObj(i -> "slug-" + i).toList();
		// Stored in another order than they are returned in.
		store(expected.reversed().stream().map(s -> product(s, "Same", null, "vitamin", "tablet")).toArray(
				ProductDocument[]::new));

		List<String> seen = new ArrayList<>();
		String cursor = null;
		int pages = 0;
		do {
			List<String> params = new ArrayList<>(List.of("limit", "3"));
			if (withText) {
				params.addAll(List.of("q", "same"));
			}
			if (cursor != null) {
				params.addAll(List.of("cursor", cursor));
			}
			MvcTestResult page = search(params.toArray(String[]::new));
			seen.addAll(slugsOf(page));
			cursor = nextCursor(page);
			pages++;
		}
		while (cursor != null);

		assertThat(seen).isEqualTo(expected);
		assertThat(pages).isEqualTo(3);
	}

	@Test
	void aFullLastPageHasNoCursor() throws Exception {
		store(product("a", "Alpha", null, "vitamin", "tablet"), product("b", "Beta", null, "vitamin", "tablet"));

		assertThat(nextCursor(search("limit", "2"))).isNull();
		assertThat(nextCursor(search("limit", "1"))).isNotNull();
	}

	/** OpenSearch refuses to page further than 10,000, so the last page before that is shorter. */
	@Test
	void theLastPossiblePageWorks() throws Exception {
		assertThat(search("limit", "100", "cursor", cursor("v1:9999"))).hasStatus(HttpStatus.OK);
	}

	@ParameterizedTest
	@ValueSource(strings = { "v1:0", "v1:-5", "v1:10000", "v1:99999999999", "v1:", "v2:5", "5" })
	void otherCursorsAreRefused(String content) {
		assertInvalid(search("cursor", cursor(content)), "/cursor", "invalid-cursor");
	}

	@ParameterizedTest
	@CsvSource({ "limit, 0, out-of-range", "limit, 101, out-of-range", "limit, synthetic-secret, type-mismatch",
			"q, '', size", "form, '', size", "cursor, synthetic-secret!, invalid-cursor" })
	void invalidValuesAreRefusedWithoutRepeatingThem(String name, String value, String code) throws Exception {
		MvcTestResult result = search(name, value);

		assertInvalid(result, "/" + name, code);
		assertThat(result.getResponse().getContentAsString()).doesNotContain("synthetic-secret");
	}

	@Test
	void textsAndTagListsHaveALimit() {
		assertThat(search("q", "x".repeat(100))).hasStatus(HttpStatus.OK);
		assertInvalid(search("q", "x".repeat(101)), "/q", "size");
		String[] tags = IntStream.range(0, 22).mapToObj(i -> i % 2 == 0 ? "dietaryTag" : "vegan").toArray(String[]::new);
		assertInvalid(search(tags), "/dietaryTag", "size");
	}

	@Test
	void aSearchIsNotLogged(CapturedOutput output) {
		assertThat(search("q", "synthetic-secret")).hasStatus(HttpStatus.OK);
		assertThat(output.getAll()).doesNotContain("synthetic-secret");
	}

	private ProductDocument product(String slug, String name, String description, String type, String form,
			String... tags) {
		return new ProductDocument(slug, name, brand, description, type, form, List.of(tags),
				List.of(new ProductDocument.Variant(VARIANT, "VC-1", BigDecimal.TEN, "count")));
	}

	private void store(ProductDocument... products) throws Exception {
		List<Change> changes = new ArrayList<>();
		for (ProductDocument product : products) {
			changes.add(new Change(newId(), 1, Optional.of(product)));
		}
		assertThat(index.apply(changes)).isEmpty();
		client.indices().refresh(r -> r.index(index.name()));
	}

	/** Only this test's products. */
	private MvcTestResult search(String... params) {
		String[] all = new String[params.length + 2];
		System.arraycopy(params, 0, all, 0, params.length);
		all[params.length] = "brand";
		all[params.length + 1] = brand;
		return get(all);
	}

	private MvcTestResult get(String... params) {
		var request = mvc.get().uri("/api/v1/products").header("Authorization", "Bearer " + TestTokens.read());
		for (int i = 0; i < params.length; i += 2) {
			request.param(params[i], params[i + 1]);
		}
		return request.exchange();
	}

	private List<String> slugs(String... params) throws Exception {
		return slugsOf(search(params));
	}

	private static List<String> slugsOf(MvcTestResult result) throws Exception {
		assertThat(result).hasStatus(HttpStatus.OK);
		return JsonPath.read(result.getResponse().getContentAsString(), "$.items[*].slug");
	}

	private static String nextCursor(MvcTestResult result) throws Exception {
		List<String> found = JsonPath.read(result.getResponse().getContentAsString(), "$[?(@.nextCursor)].nextCursor");
		return found.isEmpty() ? null : found.getFirst();
	}

	private static String cursor(String content) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(content.getBytes());
	}

	private static void assertInvalid(MvcTestResult result, String pointer, String code) {
		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/validation");
		assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").asString().startsWith(pointer);
		assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo(code);
	}

}
