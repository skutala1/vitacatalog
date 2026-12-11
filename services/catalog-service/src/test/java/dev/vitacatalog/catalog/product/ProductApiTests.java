package dev.vitacatalog.catalog.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import dev.vitacatalog.catalog.ApiTestSupport;

/**
 * Products, variants and their lifecycle through HTTP, against real PostgreSQL.
 * Registry used throughout (synthetic): type {@code protein-powder} requires the product attribute
 * {@code primary_ingredient} and the variant attribute {@code flavor}; {@code potency_per_serving} is optional.
 */
class ProductApiTests extends ApiTestSupport {

	private static final String PRODUCTS = API + "/products";

	@BeforeEach
	void registry() {
		created(API + "/attribute-definitions", """
				{"code":"primary_ingredient","dataType":"string","level":"product","label":"Primary ingredient",
				 "filterable":true,"searchable":true}""");
		created(API + "/attribute-definitions", """
				{"code":"potency_per_serving","dataType":"decimal","level":"product","unit":"mg","label":"Potency",
				 "constraints":{"min":0},"filterable":false,"searchable":false}""");
		created(API + "/attribute-definitions", """
				{"code":"flavor","dataType":"enum","level":"variant","label":"Flavor",
				 "allowedValues":["vanilla","chocolate"],"filterable":true,"searchable":false}""");
		created(API + "/attribute-definitions", """
				{"code":"origin","dataType":"string","level":"product","label":"Origin","filterable":false,"searchable":false}""");
		created(API + "/product-types", """
				{"code":"protein-powder","name":"Protein powder","attributes":[
				  {"attributeCode":"primary_ingredient","required":true},
				  {"attributeCode":"potency_per_serving","required":false},
				  {"attributeCode":"flavor","required":true}]}""");
		created(API + "/product-types", "{\"code\":\"vitamin\",\"name\":\"Vitamin\",\"attributes\":[]}");
	}

	@Nested
	class Products {

		@Test
		void createStartsInDraft() {
			MvcTestResult result = created(PRODUCTS, product("whey-vanilla", "{\"primary_ingredient\":\"whey\"}",
					"[\"vegetarian\",\"gluten_free\",\"vegetarian\"]"));

			assertThat(result).headers().hasValue("ETag", "\"0\"");
			String id = read(result, "$.id");
			assertThat(result.getResponse().getHeader("Location")).endsWith(PRODUCTS + "/" + id);
			assertThat(result).bodyJson().extractingPath("$.lifecycleState").isEqualTo("draft");
			assertThat(result).bodyJson().extractingPath("$.dietaryTags").asArray().containsExactly("vegetarian", "gluten_free");

			MvcTestResult read = get(PRODUCTS + "/" + id);
			assertThat(read).hasStatusOk();
			assertThat(read).headers().hasValue("ETag", "\"0\"");
			assertThat(read).bodyJson().extractingPath("$.createdAt").isEqualTo(read(result, "$.createdAt"));
		}

		@Test
		void slugIsUnique() {
			created(PRODUCTS, product("whey-vanilla", "{}", "[]"));
			assertProblem(post(PRODUCTS, product("whey-vanilla", "{}", "[]")), HttpStatus.CONFLICT, "slug-taken");
		}

		@Test
		void productTypeMustExistAndBeActive() {
			MvcTestResult unknown = post(PRODUCTS, product("fish-oil", "{}", "[]").replace("protein-powder", "no-such-type"));
			assertProblem(unknown, HttpStatus.BAD_REQUEST, "validation");
			assertThat(unknown).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/productType");

			post(API + "/product-types/vitamin/deprecate", null, "\"0\"");
			MvcTestResult deprecated = post(PRODUCTS, product("vitamin-c", "{}", "[]").replace("protein-powder", "vitamin"));
			assertProblem(deprecated, HttpStatus.CONFLICT, "product-type-deprecated");
		}

		@Test
		void attributesAreValidatedAgainstTheRegistryOneErrorPerKey() {
			MvcTestResult result = post(PRODUCTS, product("whey-vanilla", """
					{"primary_ingredient":42,"flavor":"vanilla","no_such":"x","potency_per_serving":-1}""", "[]"));

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[*].pointer").asArray().containsExactly(
					"/attributes/flavor", "/attributes/no_such", "/attributes/potency_per_serving", "/attributes/primary_ingredient");
			assertThat(result).bodyJson().extractingPath("$.errors[*].code").asArray()
				.containsExactly("wrong-level", "unknown-attribute", "out-of-range", "type-mismatch");
		}

		@Test
		void attributeMustBeListedByTheProductType() {
			MvcTestResult result = post(PRODUCTS, product("whey-vanilla", "{\"origin\":\"synthetic\"}", "[]"));

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo("not-allowed-for-type");
		}

		@Test
		void updateNeedsCurrentVersionAndSlugFreezesOnActivation() {
			String id = draftProduct("whey-vanilla");
			assertProblem(put(PRODUCTS + "/" + id, product("whey-v2", "{}", "[]"), null), HttpStatus.PRECONDITION_REQUIRED,
					"precondition-required");
			assertProblem(put(PRODUCTS + "/" + id, product("whey-v2", "{}", "[]"), "\"9\""), HttpStatus.PRECONDITION_FAILED,
					"stale-version");

			MvcTestResult renamed = put(PRODUCTS + "/" + id, product("whey-v2", "{\"primary_ingredient\":\"whey\"}", "[]"), "\"0\"");
			assertThat(renamed).hasStatusOk();
			assertThat(renamed).headers().hasValue("ETag", "\"1\"");

			activateWithNewVariant(id, "\"1\"", "VC-000001-500");
			String etag = get(PRODUCTS + "/" + id).getResponse().getHeader("ETag");
			MvcTestResult frozen = put(PRODUCTS + "/" + id, product("whey-v3", "{\"primary_ingredient\":\"whey\"}", "[]"), etag);
			assertProblem(frozen, HttpStatus.CONFLICT, "field-immutable");
			assertThat(frozen).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/slug");
		}

		@Test
		void activationReportsEveryUnmetRequirement() {
			String id = created(PRODUCTS, product("whey-vanilla", "{}", "[]")).getResponse().getHeader("Location");
			String variantId = read(created(id + "/variants", variant("VC-000001-500", "{}")), "$.id");

			MvcTestResult result = post(id + "/activate", "{\"variantIds\":[\"" + variantId + "\"]}", "\"0\"");

			assertProblem(result, HttpStatus.CONFLICT, "activation-requirements-unmet");
			assertThat(result).bodyJson().extractingPath("$.errors[*].pointer").asArray()
				.containsExactly("/attributes/primary_ingredient", "/variantIds/0");
			assertThat(result).bodyJson().extractingPath("$.errors[1].code").isEqualTo("required-attributes-missing");
		}

		@Test
		void activationNeedsAnActiveVariant() {
			String id = draftProduct("whey-vanilla");

			MvcTestResult result = post(PRODUCTS + "/" + id + "/activate", null, "\"0\"");

			assertProblem(result, HttpStatus.CONFLICT, "activation-requirements-unmet");
			assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo("active-variant-required");
		}

		@Test
		void activateThenDiscontinueThenReactivate() {
			String id = draftProduct("whey-vanilla");
			String variantId = activateWithNewVariant(id, "\"0\"", "VC-000001-500");
			assertThat(get(PRODUCTS + "/" + id)).bodyJson().extractingPath("$.lifecycleState").isEqualTo("active");
			assertThat(get(PRODUCTS + "/" + id + "/variants/" + variantId)).bodyJson()
				.extractingPath("$.lifecycleState").isEqualTo("active");

			MvcTestResult discontinued = post(PRODUCTS + "/" + id + "/discontinue", null, etag(PRODUCTS + "/" + id));
			assertThat(discontinued).hasStatusOk();
			assertThat(discontinued).bodyJson().extractingPath("$.lifecycleState").isEqualTo("discontinued");
			assertThat(get(PRODUCTS + "/" + id + "/variants/" + variantId)).bodyJson()
				.extractingPath("$.lifecycleState").isEqualTo("discontinued");

			assertProblem(post(PRODUCTS + "/" + id + "/variants", variant("VC-000002-1000", "{\"flavor\":\"vanilla\"}")),
					HttpStatus.CONFLICT, "invalid-state");
			assertProblem(post(PRODUCTS + "/" + id + "/reactivate", "{\"variantIds\":[]}", etag(PRODUCTS + "/" + id)),
					HttpStatus.BAD_REQUEST, "validation");

			MvcTestResult reactivated = post(PRODUCTS + "/" + id + "/reactivate", "{\"variantIds\":[\"" + variantId + "\"]}",
					etag(PRODUCTS + "/" + id));
			assertThat(reactivated).hasStatusOk();
			assertThat(reactivated).bodyJson().extractingPath("$.lifecycleState").isEqualTo("active");
			assertThat(get(PRODUCTS + "/" + id + "/variants/" + variantId)).bodyJson()
				.extractingPath("$.lifecycleState").isEqualTo("active");
		}

		@Test
		void invalidTransitionsAreRefused() {
			String id = draftProduct("whey-vanilla");
			assertProblem(post(PRODUCTS + "/" + id + "/discontinue", null, "\"0\""), HttpStatus.CONFLICT, "invalid-transition");
			assertProblem(post(PRODUCTS + "/" + id + "/reactivate", "{\"variantIds\":[\"" + id + "\"]}", "\"0\""),
					HttpStatus.CONFLICT, "invalid-transition");
		}

		@Test
		void activeProductCannotDropARequiredAttribute() {
			String id = draftProduct("whey-vanilla");
			activateWithNewVariant(id, "\"0\"", "VC-000001-500");

			MvcTestResult result = put(PRODUCTS + "/" + id, product("whey-vanilla", "{}", "[]"), etag(PRODUCTS + "/" + id));

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/attributes/primary_ingredient");
			assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo("required");
		}

		@Test
		void deprecatedAttributeKeepsItsValueButCannotBeNewlySet() {
			String id = created(PRODUCTS, product("whey-vanilla", "{\"primary_ingredient\":\"whey\",\"potency_per_serving\":20}", "[]"))
				.getResponse()
				.getHeader("Location");
			post(API + "/attribute-definitions/potency_per_serving/deprecate", null, "\"0\"");

			MvcTestResult keep = put(id, product("whey-vanilla", "{\"primary_ingredient\":\"whey isolate\",\"potency_per_serving\":20}", "[]"),
					"\"0\"");
			assertThat(keep).as(body(keep)).hasStatusOk();

			MvcTestResult change = put(id, product("whey-vanilla", "{\"primary_ingredient\":\"whey\",\"potency_per_serving\":25}", "[]"),
					"\"1\"");
			assertProblem(change, HttpStatus.BAD_REQUEST, "validation");
			assertThat(change).bodyJson().extractingPath("$.errors[0].code").isEqualTo("attribute-deprecated");
		}

		@Test
		void onlyDraftsAreDeletedTogetherWithTheirVariants() {
			String draft = draftProduct("whey-vanilla");
			created(PRODUCTS + "/" + draft + "/variants", variant("VC-000001-500", "{\"flavor\":\"vanilla\"}"));
			assertThat(delete(PRODUCTS + "/" + draft, "\"0\"")).hasStatus(HttpStatus.NO_CONTENT);
			assertProblem(get(PRODUCTS + "/" + draft), HttpStatus.NOT_FOUND, "not-found");
			assertThat(jdbc.queryForObject("SELECT count(*) FROM variant", Integer.class)).isZero();

			String active = draftProduct("whey-chocolate");
			activateWithNewVariant(active, "\"0\"", "VC-000002-500");
			assertProblem(delete(PRODUCTS + "/" + active, etag(PRODUCTS + "/" + active)), HttpStatus.CONFLICT, "not-deletable");
		}

		@Test
		void listFiltersAndPagesNewestFirst() {
			created(PRODUCTS, product("p-one", "{}", "[\"vegan\"]"));
			created(PRODUCTS, product("p-two", "{}", "[\"vegan\",\"gluten_free\"]"));
			created(PRODUCTS, product("p-three", "{}", "[]").replace("protein-powder", "vitamin"));

			MvcTestResult first = get(PRODUCTS + "?limit=2");
			assertThat(first).bodyJson().extractingPath("$.items[*].slug").asArray().containsExactly("p-three", "p-two");
			String cursor = read(first, "$.nextCursor");
			MvcTestResult second = get(PRODUCTS + "?limit=2&cursor=" + cursor);
			assertThat(second).bodyJson().extractingPath("$.items[*].slug").asArray().containsExactly("p-one");
			assertThat(second).bodyJson().extractingPath("$.nextCursor").isNull();

			assertThat(get(PRODUCTS + "?dietaryTag=vegan&dietaryTag=gluten_free")).bodyJson()
				.extractingPath("$.items[*].slug").asArray().containsExactly("p-two");
			assertThat(get(PRODUCTS + "?productType=vitamin")).bodyJson()
				.extractingPath("$.items[*].slug").asArray().containsExactly("p-three");
			assertThat(get(PRODUCTS + "?lifecycleState=active")).bodyJson()
				.extractingPath("$.items").asArray().isEmpty();
			assertProblem(get(PRODUCTS + "?dietaryTag=keto"), HttpStatus.BAD_REQUEST, "validation");
			assertProblem(get(PRODUCTS + "?cursor=bogus"), HttpStatus.BAD_REQUEST, "validation");
		}

	}

	@Nested
	class Variants {

		@Test
		void createListAndGet() {
			String id = draftProduct("whey-vanilla");
			MvcTestResult result = created(PRODUCTS + "/" + id + "/variants", variant("VC-000001-500", "{\"flavor\":\"vanilla\"}"));

			assertThat(result).headers().hasValue("ETag", "\"0\"");
			assertThat(result).bodyJson().extractingPath("$.lifecycleState").isEqualTo("draft");
			assertThat(result).bodyJson().extractingPath("$.packQuantity").isEqualTo(500);
			assertThat(get(PRODUCTS + "/" + id + "/variants")).bodyJson()
				.extractingPath("$.items[*].sku").asArray().containsExactly("VC-000001-500");
		}

		@Test
		void skuIsUniqueAndQuantityPrecisionIsLimited() {
			String id = draftProduct("whey-vanilla");
			created(PRODUCTS + "/" + id + "/variants", variant("VC-000001-500", "{}"));
			assertProblem(post(PRODUCTS + "/" + id + "/variants", variant("VC-000001-500", "{}")), HttpStatus.CONFLICT, "sku-taken");

			MvcTestResult precise = post(PRODUCTS + "/" + id + "/variants",
					variant("VC-000001-501", "{}").replace("\"packQuantity\":500", "\"packQuantity\":1.2345"));
			assertProblem(precise, HttpStatus.BAD_REQUEST, "validation");
			assertThat(precise).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/packQuantity");
		}

		@Test
		void variantAttributesAreValidated() {
			String id = draftProduct("whey-vanilla");
			MvcTestResult result = post(PRODUCTS + "/" + id + "/variants", variant("VC-000001-500", "{\"flavor\":\"mint\"}"));

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo("not-allowed-value");
		}

		@Test
		void variantOfAnotherProductIsNotFound() {
			String first = draftProduct("whey-vanilla");
			String second = draftProduct("whey-chocolate");
			String variantId = read(created(PRODUCTS + "/" + first + "/variants", variant("VC-000001-500", "{}")), "$.id");

			assertProblem(get(PRODUCTS + "/" + second + "/variants/" + variantId), HttpStatus.NOT_FOUND, "not-found");
		}

		@Test
		void activateNeedsAnActiveProductAndRequiredAttributes() {
			String id = draftProduct("whey-vanilla");
			String bare = read(created(PRODUCTS + "/" + id + "/variants", variant("VC-000001-500", "{}")), "$.id");
			assertProblem(post(PRODUCTS + "/" + id + "/variants/" + bare + "/activate", null, "\"0\""), HttpStatus.CONFLICT,
					"invalid-state");

			activateWithNewVariant(id, "\"0\"", "VC-000002-500");
			MvcTestResult missing = post(PRODUCTS + "/" + id + "/variants/" + bare + "/activate", null, "\"0\"");
			assertProblem(missing, HttpStatus.CONFLICT, "activation-requirements-unmet");
			assertThat(missing).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/attributes/flavor");
		}

		@Test
		void lastActiveVariantCannotBeDiscontinued() {
			String id = draftProduct("whey-vanilla");
			String first = activateWithNewVariant(id, "\"0\"", "VC-000001-500");
			String variants = PRODUCTS + "/" + id + "/variants/";
			assertProblem(post(variants + first + "/discontinue", null, "\"1\""), HttpStatus.CONFLICT, "last-active-variant");

			String second = read(created(PRODUCTS + "/" + id + "/variants", variant("VC-000001-1000", "{\"flavor\":\"chocolate\"}")),
					"$.id");
			assertThat(post(variants + second + "/activate", null, "\"0\"")).hasStatusOk();
			MvcTestResult discontinued = post(variants + first + "/discontinue", null, "\"1\"");
			assertThat(discontinued).hasStatusOk();
			assertThat(discontinued).bodyJson().extractingPath("$.lifecycleState").isEqualTo("discontinued");
		}

		/**
		 * Two requests race to discontinue the two active variants. Without the product row lock both
		 * could see two active variants and both succeed, leaving an active product with none.
		 */
		@Test
		void concurrentDiscontinuesKeepOneVariantActive() throws Exception {
			String id = draftProduct("whey-vanilla");
			String first = activateWithNewVariant(id, "\"0\"", "VC-000001-500");
			String second = read(created(PRODUCTS + "/" + id + "/variants", variant("VC-000001-1000", "{\"flavor\":\"chocolate\"}")),
					"$.id");
			String variants = PRODUCTS + "/" + id + "/variants/";
			assertThat(post(variants + second + "/activate", null, "\"0\"")).hasStatusOk();

			var start = new CountDownLatch(1);
			try (var pool = Executors.newFixedThreadPool(2)) {
				var a = pool.submit(() -> {
					start.await();
					return post(variants + first + "/discontinue", null, "\"1\"").getResponse().getStatus();
				});
				var b = pool.submit(() -> {
					start.await();
					return post(variants + second + "/discontinue", null, "\"1\"").getResponse().getStatus();
				});
				start.countDown();
				assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(200, 409);
			}
			assertThat(jdbc.queryForObject("SELECT count(*) FROM variant WHERE lifecycle_state = 'active'", Integer.class))
				.isEqualTo(1);
		}

		@Test
		void skuFreezesOnActivationAndOnlyDraftsAreDeleted() {
			String id = draftProduct("whey-vanilla");
			String variantId = activateWithNewVariant(id, "\"0\"", "VC-000001-500");
			String uri = PRODUCTS + "/" + id + "/variants/" + variantId;

			assertProblem(put(uri, variant("VC-000009-500", "{\"flavor\":\"vanilla\"}"), "\"1\""), HttpStatus.CONFLICT,
					"field-immutable");
			MvcTestResult resized = put(uri, variant("VC-000001-500", "{\"flavor\":\"chocolate\"}"), "\"1\"");
			assertThat(resized).hasStatusOk();
			assertThat(resized).headers().hasValue("ETag", "\"2\"");
			assertProblem(delete(uri, "\"2\""), HttpStatus.CONFLICT, "not-deletable");
		}

	}

	// ---- helpers -------------------------------------------------------------------------------

	private static String product(String slug, String attributes, String dietaryTags) {
		return """
				{"slug":"%s","name":"Synthetic Whey","brand":"Vitacat Basics","productType":"protein-powder",
				 "form":"powder","dietaryTags":%s,"attributes":%s}""".formatted(slug, dietaryTags, attributes);
	}

	private static String variant(String sku, String attributes) {
		return """
				{"sku":"%s","packQuantity":500,"packUnit":"g","servingsPerContainer":16,"attributes":%s}"""
			.formatted(sku, attributes);
	}

	/** A draft protein powder that has its required product attribute. Returns its id. */
	private String draftProduct(String slug) {
		return read(created(PRODUCTS, product(slug, "{\"primary_ingredient\":\"whey\"}", "[]")), "$.id");
	}

	/** Adds a complete draft variant and activates the product with it. Returns the variant id. */
	private String activateWithNewVariant(String productId, String productETag, String sku) {
		String variantId = read(created(PRODUCTS + "/" + productId + "/variants", variant(sku, "{\"flavor\":\"vanilla\"}")), "$.id");
		MvcTestResult activated = post(PRODUCTS + "/" + productId + "/activate", "{\"variantIds\":[\"" + variantId + "\"]}",
				productETag);
		assertThat(activated).as(body(activated)).hasStatusOk();
		return variantId;
	}

	private String etag(String uri) {
		return get(uri).getResponse().getHeader("ETag");
	}

}
