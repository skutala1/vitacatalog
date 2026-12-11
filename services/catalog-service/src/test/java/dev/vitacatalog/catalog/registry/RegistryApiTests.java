package dev.vitacatalog.catalog.registry;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import dev.vitacatalog.catalog.TestcontainersConfiguration;

/**
 * Product types and the attribute registry through HTTP, against real PostgreSQL.
 * Requests commit for real (no test transaction), so tables are emptied before each test.
 * All data is synthetic.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class RegistryApiTests {

	private static final String DEFINITIONS = "/api/v1/attribute-definitions";

	private static final String TYPES = "/api/v1/product-types";

	@Autowired
	MockMvcTester mvc;

	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void emptyTables() {
		jdbc.execute("TRUNCATE variant, product, product_type_attribute, product_type, attribute_definition");
	}

	@Nested
	class AttributeDefinitions {

		@Test
		void createThenGet() {
			MvcTestResult created = post(DEFINITIONS, """
					{"code":"potency_per_serving","dataType":"decimal","level":"product","unit":"mg",
					 "label":"Potency per serving","constraints":{"min":0},"filterable":true,"searchable":false}""");

			assertThat(created).hasStatus(HttpStatus.CREATED);
			assertThat(created).headers().hasValue("ETag", "\"0\"");
			assertThat(created.getResponse().getHeader("Location")).endsWith(DEFINITIONS + "/potency_per_serving");
			assertThat(created).bodyJson().extractingPath("$.status").isEqualTo("active");
			assertThat(created).bodyJson().extractingPath("$.unit").isEqualTo("mg");

			MvcTestResult read = mvc.get().uri(DEFINITIONS + "/potency_per_serving").exchange();
			assertThat(read).hasStatusOk();
			assertThat(read).headers().hasValue("ETag", "\"0\"");
			assertThat(read).bodyJson().extractingPath("$.constraints.min").isEqualTo(0);
		}

		@Test
		void duplicateCodeIsRefused() {
			createString("primary_ingredient", "product");
			MvcTestResult again = post(DEFINITIONS, stringDefinition("primary_ingredient", "product"));

			assertProblem(again, HttpStatus.CONFLICT, "code-taken");
		}

		@Test
		void enumNeedsAllowedValues() {
			MvcTestResult result = post(DEFINITIONS, """
					{"code":"flavor","dataType":"enum","level":"variant","label":"Flavor","filterable":true,"searchable":false}""");

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/allowedValues");
			assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo("required");
		}

		@Test
		void unitOnlyForNumbers() {
			MvcTestResult result = post(DEFINITIONS, """
					{"code":"origin","dataType":"string","level":"product","unit":"mg","label":"Origin",
					 "filterable":false,"searchable":false}""");

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/unit");
		}

		@Test
		void invalidPatternIsRefusedWithoutEchoingIt() {
			MvcTestResult result = post(DEFINITIONS, """
					{"code":"lot_code","dataType":"string","level":"variant","label":"Lot code",
					 "constraints":{"pattern":"[unclosed-SYNTHETIC"},"filterable":false,"searchable":false}""");

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo("invalid-pattern");
			assertThat(body(result)).doesNotContain("unclosed-SYNTHETIC");
		}

		@Test
		void bodyFieldsAreValidatedAgainstTheSpec() {
			MvcTestResult result = post(DEFINITIONS, stringDefinition("Not_Snake", "product"));

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/code");
		}

		@Test
		void malformedJsonIsRefusedWithoutEchoingIt() {
			MvcTestResult result = post(DEFINITIONS, "{\"code\": SYNTHETIC-garbage");

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(body(result)).doesNotContain("SYNTHETIC-garbage");
		}

		@Test
		void updateNeedsCurrentVersion() {
			createString("primary_ingredient", "product");
			String body = """
					{"label":"Main ingredient","filterable":true,"searchable":true}""";

			assertProblem(put(DEFINITIONS + "/primary_ingredient", body, null), HttpStatus.PRECONDITION_REQUIRED,
					"precondition-required");
			assertProblem(put(DEFINITIONS + "/primary_ingredient", body, "\"7\""), HttpStatus.PRECONDITION_FAILED,
					"stale-version");

			MvcTestResult updated = put(DEFINITIONS + "/primary_ingredient", body, "\"0\"");
			assertThat(updated).hasStatusOk();
			assertThat(updated).headers().hasValue("ETag", "\"1\"");
			assertThat(updated).bodyJson().extractingPath("$.label").isEqualTo("Main ingredient");
		}

		@Test
		void allowedValueInUseCannotBeRemovedButNewOnesCanBeAdded() {
			post(DEFINITIONS, """
					{"code":"flavor","dataType":"enum","level":"product","label":"Flavor",
					 "allowedValues":["vanilla","chocolate"],"filterable":true,"searchable":false}""");
			insertProductType("protein-powder");
			insertProduct("protein-powder", "vanilla-whey", "{\"flavor\":\"vanilla\"}");

			MvcTestResult removing = put(DEFINITIONS + "/flavor", """
					{"label":"Flavor","allowedValues":["chocolate"],"filterable":true,"searchable":false}""", "\"0\"");
			assertProblem(removing, HttpStatus.CONFLICT, "definition-change-conflicts-with-data");
			assertThat(removing).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/allowedValues");

			MvcTestResult adding = put(DEFINITIONS + "/flavor", """
					{"label":"Flavor","allowedValues":["vanilla","chocolate","unflavored"],"filterable":true,"searchable":false}""",
					"\"0\"");
			assertThat(adding).hasStatusOk();
		}

		@Test
		void tighterConstraintThatBreaksStoredValuesIsRefused() {
			post(DEFINITIONS, """
					{"code":"potency_per_serving","dataType":"decimal","level":"product","unit":"mg",
					 "label":"Potency","filterable":false,"searchable":false}""");
			insertProductType("vitamin");
			insertProduct("vitamin", "vitamin-c", "{\"potency_per_serving\":500}");

			MvcTestResult result = put(DEFINITIONS + "/potency_per_serving", """
					{"label":"Potency","constraints":{"max":100},"filterable":false,"searchable":false}""", "\"0\"");

			assertProblem(result, HttpStatus.CONFLICT, "definition-change-conflicts-with-data");
			assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/constraints");
		}

		@Test
		void deprecateIsPermanentAndIdempotent() {
			createString("primary_ingredient", "product");

			MvcTestResult first = post(DEFINITIONS + "/primary_ingredient/deprecate", null, "\"0\"");
			assertThat(first).hasStatusOk();
			assertThat(first).bodyJson().extractingPath("$.status").isEqualTo("deprecated");
			assertThat(first).headers().hasValue("ETag", "\"1\"");

			MvcTestResult again = post(DEFINITIONS + "/primary_ingredient/deprecate", null, "\"1\"");
			assertThat(again).hasStatusOk();
			assertThat(again).headers().hasValue("ETag", "\"1\"");
		}

		@Test
		void deleteOnlyWhileUnused() {
			createString("primary_ingredient", "product");
			post(TYPES, """
					{"code":"vitamin","name":"Vitamin","attributes":[{"attributeCode":"primary_ingredient","required":true}]}""");

			assertProblem(delete(DEFINITIONS + "/primary_ingredient", "\"0\""), HttpStatus.CONFLICT, "in-use");

			createString("origin", "product");
			assertThat(delete(DEFINITIONS + "/origin", "\"0\"")).hasStatus(HttpStatus.NO_CONTENT);
			assertProblem(mvc.get().uri(DEFINITIONS + "/origin").exchange(), HttpStatus.NOT_FOUND, "not-found");
		}

		@Test
		void listPagesByCodeAndFilters() {
			createString("a_one", "product");
			createString("b_two", "variant");
			createString("c_three", "product");

			MvcTestResult first = mvc.get().uri(DEFINITIONS + "?limit=2").exchange();
			assertThat(first).bodyJson().extractingPath("$.items[*].code").asArray().containsExactly("a_one", "b_two");
			String cursor = com.jayway.jsonpath.JsonPath.read(body(first), "$.nextCursor");
			assertThat(cursor).isNotBlank();

			MvcTestResult second = mvc.get().uri(DEFINITIONS + "?limit=2&cursor=" + cursor).exchange();
			assertThat(second).bodyJson().extractingPath("$.items[*].code").asArray().containsExactly("c_three");
			assertThat(second).bodyJson().extractingPath("$.nextCursor").isNull();

			MvcTestResult variants = mvc.get().uri(DEFINITIONS + "?level=variant").exchange();
			assertThat(variants).bodyJson().extractingPath("$.items[*].code").asArray().containsExactly("b_two");

			assertProblem(mvc.get().uri(DEFINITIONS + "?cursor=not-a-cursor").exchange(), HttpStatus.BAD_REQUEST,
					"validation");
			assertProblem(mvc.get().uri(DEFINITIONS + "?limit=500").exchange(), HttpStatus.BAD_REQUEST, "validation");
		}

	}

	@Nested
	class ProductTypes {

		@Test
		void createShowsAttributesWithTheirLevel() {
			createString("primary_ingredient", "product");
			createString("flavor_note", "variant");

			MvcTestResult created = post(TYPES, """
					{"code":"protein-powder","name":"Protein powder","attributes":[
					  {"attributeCode":"primary_ingredient","required":true},
					  {"attributeCode":"flavor_note","required":false}]}""");

			assertThat(created).hasStatus(HttpStatus.CREATED);
			assertThat(created).headers().hasValue("ETag", "\"0\"");
			assertThat(created).bodyJson().extractingPath("$.attributes[*].attributeCode").asArray()
				.containsExactly("flavor_note", "primary_ingredient");
			assertThat(created).bodyJson().extractingPath("$.attributes[0].level").isEqualTo("variant");

			MvcTestResult list = mvc.get().uri(TYPES + "?status=active").exchange();
			assertThat(list).bodyJson().extractingPath("$.items[*].code").asArray().containsExactly("protein-powder");
		}

		@Test
		void unknownAndDuplicateAttributesAreRefused() {
			createString("primary_ingredient", "product");

			MvcTestResult result = post(TYPES, """
					{"code":"vitamin","name":"Vitamin","attributes":[
					  {"attributeCode":"primary_ingredient","required":true},
					  {"attributeCode":"primary_ingredient","required":false},
					  {"attributeCode":"no_such_attribute","required":false}]}""");

			assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
			assertThat(result).bodyJson().extractingPath("$.errors[0].pointer").isEqualTo("/attributes/1/attributeCode");
			assertThat(result).bodyJson().extractingPath("$.errors[0].code").isEqualTo("duplicate");
			assertThat(result).bodyJson().extractingPath("$.errors[1].code").isEqualTo("unknown-attribute");
		}

		@Test
		void deprecatedAttributeCannotBeAddedButMayStay() {
			createString("primary_ingredient", "product");
			createString("legacy_note", "product");
			post(TYPES, """
					{"code":"vitamin","name":"Vitamin","attributes":[{"attributeCode":"legacy_note","required":false}]}""");
			post(DEFINITIONS + "/legacy_note/deprecate", null, "\"0\"");
			post(DEFINITIONS + "/primary_ingredient/deprecate", null, "\"0\"");

			MvcTestResult adding = put(TYPES + "/vitamin", """
					{"name":"Vitamin","attributes":[{"attributeCode":"legacy_note","required":false},
					  {"attributeCode":"primary_ingredient","required":true}]}""", "\"0\"");
			assertProblem(adding, HttpStatus.CONFLICT, "attribute-deprecated");

			MvcTestResult keeping = put(TYPES + "/vitamin", """
					{"name":"Vitamins","attributes":[{"attributeCode":"legacy_note","required":true}]}""", "\"0\"");
			assertThat(keeping).hasStatusOk();
			assertThat(keeping).headers().hasValue("ETag", "\"1\"");
		}

		@Test
		void attributeWithStoredValuesCannotBeRemoved() {
			createString("primary_ingredient", "product");
			createString("origin", "product");
			post(TYPES, """
					{"code":"vitamin","name":"Vitamin","attributes":[
					  {"attributeCode":"primary_ingredient","required":true},{"attributeCode":"origin","required":false}]}""");
			insertProduct("vitamin", "vitamin-d3", "{\"primary_ingredient\":\"cholecalciferol\"}");

			MvcTestResult removingUsed = put(TYPES + "/vitamin", """
					{"name":"Vitamin","attributes":[{"attributeCode":"origin","required":false}]}""", "\"0\"");
			assertProblem(removingUsed, HttpStatus.CONFLICT, "attribute-in-use");

			MvcTestResult removingUnused = put(TYPES + "/vitamin", """
					{"name":"Vitamin","attributes":[{"attributeCode":"primary_ingredient","required":true}]}""", "\"0\"");
			assertThat(removingUnused).hasStatusOk();
			assertThat(removingUnused).bodyJson().extractingPath("$.attributes[*].attributeCode").asArray()
				.containsExactly("primary_ingredient");
		}

		@Test
		void changingOnlyRequiredBumpsTheVersion() {
			createString("primary_ingredient", "product");
			post(TYPES, """
					{"code":"vitamin","name":"Vitamin","attributes":[{"attributeCode":"primary_ingredient","required":false}]}""");

			MvcTestResult result = put(TYPES + "/vitamin", """
					{"name":"Vitamin","attributes":[{"attributeCode":"primary_ingredient","required":true}]}""", "\"0\"");

			assertThat(result).hasStatusOk();
			assertThat(result).headers().hasValue("ETag", "\"1\"");
			assertThat(result).bodyJson().extractingPath("$.attributes[0].required").isEqualTo(true);
		}

		@Test
		void deleteOnlyWhileNoProductUsesIt() {
			post(TYPES, "{\"code\":\"vitamin\",\"name\":\"Vitamin\",\"attributes\":[]}");
			post(TYPES, "{\"code\":\"mineral\",\"name\":\"Mineral\",\"attributes\":[]}");
			insertProduct("vitamin", "vitamin-d3", "{}");

			assertProblem(delete(TYPES + "/vitamin", "\"0\""), HttpStatus.CONFLICT, "in-use");
			assertThat(delete(TYPES + "/mineral", "\"0\"")).hasStatus(HttpStatus.NO_CONTENT);
		}

		@Test
		void deprecate() {
			post(TYPES, "{\"code\":\"vitamin\",\"name\":\"Vitamin\",\"attributes\":[]}");

			MvcTestResult result = post(TYPES + "/vitamin/deprecate", null, "\"0\"");

			assertThat(result).hasStatusOk();
			assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("deprecated");
			assertThat(mvc.get().uri(TYPES + "?status=active").exchange()).bodyJson()
				.extractingPath("$.items").asArray().isEmpty();
		}

		@Test
		void pathValuesAreValidatedAgainstTheSpec() {
			assertProblem(mvc.get().uri(TYPES + "/Not-Kebab").exchange(), HttpStatus.BAD_REQUEST, "validation");
		}

	}

	@Test
	void apiIsServedOnlyUnderTheSpecBasePath() {
		assertProblem(mvc.get().uri("/product-types").exchange(), HttpStatus.NOT_FOUND, "not-found");
	}

	// ---- helpers -------------------------------------------------------------------------------

	private void createString(String code, String level) {
		assertThat(post(DEFINITIONS, stringDefinition(code, level))).hasStatus(HttpStatus.CREATED);
	}

	private static String stringDefinition(String code, String level) {
		return """
				{"code":"%s","dataType":"string","level":"%s","label":"Synthetic label","filterable":false,"searchable":false}"""
			.formatted(code, level);
	}

	private void insertProductType(String code) {
		jdbc.update("INSERT INTO product_type (code, name) VALUES (?, 'Synthetic type')", code);
	}

	private void insertProduct(String type, String slug, String attributesJson) {
		jdbc.update("""
				INSERT INTO product (slug, name, brand, product_type_code, form, attributes)
				VALUES (?, 'Synthetic Product', 'Vitacat Basics', ?, 'powder', ?::jsonb)""", slug, type, attributesJson);
	}

	private MvcTestResult post(String uri, String json) {
		return post(uri, json, null);
	}

	private MvcTestResult post(String uri, String json, String ifMatch) {
		return send(mvc.post().uri(uri), json, ifMatch);
	}

	private MvcTestResult put(String uri, String json, String ifMatch) {
		return send(mvc.put().uri(uri), json, ifMatch);
	}

	private MvcTestResult delete(String uri, String ifMatch) {
		return send(mvc.delete().uri(uri), null, ifMatch);
	}

	private static MvcTestResult send(MockMvcRequestBuilder request, String json, String ifMatch) {
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		if (ifMatch != null) {
			request.header("If-Match", ifMatch);
		}
		return request.exchange();
	}

	private static String body(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static void assertProblem(MvcTestResult result, HttpStatus status, String type) {
		assertThat(result).hasStatus(status);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/" + type);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(status.value());
	}

}
