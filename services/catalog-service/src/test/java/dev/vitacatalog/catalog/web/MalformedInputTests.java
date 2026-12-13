package dev.vitacatalog.catalog.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

import dev.vitacatalog.catalog.TestTokens;
import dev.vitacatalog.catalog.TestcontainersConfiguration;

/**
 * Input found by the OWASP ZAP scan that used to answer 500. Runs on a real Tomcat: MockMvc doesn't
 * parse query strings the way Tomcat does, so it can't reproduce the malformed ones.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class MalformedInputTests {

	/** JSON escape for the NUL character. */
	private static final String NUL = "\\" + "u0000";

	private final HttpClient http = HttpClient.newHttpClient();

	@Autowired
	Environment environment;

	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void emptyTables() {
		jdbc.execute("TRUNCATE product_outbox, variant, product, product_type_attribute, product_type, attribute_definition");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/products?=", "/products?limit=5&=", "/product-types?=", "/attribute-definitions?=x" })
	void malformedQueryStringIsAValidationProblem(String path) throws Exception {
		assertValidationProblem(send("GET", path, null));
	}

	@Test
	void nulInAQueryParameterIsAValidationProblem() throws Exception {
		assertValidationProblem(send("GET", "/products?brand=a%00b", null));
	}

	@Test
	void nulInATextColumnIsAValidationProblem() throws Exception {
		assertValidationProblem(send("POST", "/product-types", """
				{"code":"vitamin","name":"a%sb","attributes":[]}""".formatted(NUL)));
	}

	@Test
	void nulInAJsonbAttributeIsAValidationProblem(CapturedOutput output) throws Exception {
		assertThat(send("POST", "/attribute-definitions", """
				{"code":"origin","dataType":"string","level":"product","label":"Origin",
				 "filterable":false,"searchable":false}""").statusCode()).isEqualTo(201);
		assertThat(send("POST", "/product-types", """
				{"code":"vitamin","name":"Vitamin","attributes":[{"attributeCode":"origin","required":false}]}""")
			.statusCode()).isEqualTo(201);
		String product = """
				{"slug":"synthetic","name":"Synthetic","brand":"Vitacat Basics","productType":"vitamin",
				 "form":"tablet","attributes":{"origin":"%s"}}""";

		assertValidationProblem(send("POST", "/products", product.formatted("secretvalue" + NUL + "b")));
		// PostgreSQL's message can quote the JSON document, and Hibernate logs that message.
		assertThat(output.getAll()).contains("unsupported Unicode escape sequence").doesNotContain("secretvalue");
		assertThat(send("POST", "/products", product.formatted("ab")).statusCode()).isEqualTo(201);
	}

	@ParameterizedTest
	@ValueSource(strings = { "/products?dietaryTag=%00", "/products?dietaryTag=vegan&dietaryTag=" })
	void blankDietaryTagIsAValidationProblem(String path) throws Exception {
		assertValidationProblem(send("GET", path, null));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
			/product-types         | {"code":"other","name":"Other","attributes":[null]}
			/attribute-definitions | {"code":"size","dataType":"enum","level":"product","label":"Size","allowedValues":[null],"filterable":false,"searchable":false}
			/products              | {"slug":"synthetic","name":"Synthetic","brand":"Vitacat Basics","productType":"vitamin","form":"tablet","dietaryTags":[null]}
			/products/00000000-0000-0000-0000-000000000000/activate | {"variantIds":[null]}
			""")
	void nullInAListIsAValidationProblem(String path, String json) throws Exception {
		assertThat(send("POST", "/product-types", "{\"code\":\"vitamin\",\"name\":\"Vitamin\",\"attributes\":[]}")
			.statusCode()).isEqualTo(201);

		assertValidationProblem(send("POST", path, json));
	}

	/** Spring Security's firewall refuses these before access control and before Spring MVC. */
	@ParameterizedTest
	@ValueSource(strings = { "/products//synthetic-path", "/products;synthetic-path=1", "/products/%3Bsynthetic-path" })
	void suspiciousPathIsAValidationProblemThatDoesNotEchoThePath(String path) throws Exception {
		HttpResponse<String> response = send("GET", path, null);

		assertValidationProblem(response);
		assertThat(response.body()).doesNotContain("synthetic-path");
	}

	/** Tomcat refuses an encoded slash before our code runs, so this answer is Tomcat's own HTML page. */
	@Test
	void pathRefusedByTomcatIsNotEchoed() throws Exception {
		HttpResponse<String> response = send("GET", "/products/%2Fsynthetic-path", null);

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).doesNotContain("synthetic-path", "Exception", "Apache Tomcat/");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/product-types", "/product-types/no-such-type", "/no-such-path" })
	void everyResponseForbidsContentSniffing(String path) throws Exception {
		assertThat(send("GET", path, null).headers().allValues("X-Content-Type-Options")).containsExactly("nosniff");
	}

	/** Spring's FormContentFilter would parse these before any controller or exception handler runs. */
	@Test
	void malformedFormBodyIsUnsupportedAndForbidsContentSniffing() throws Exception {
		HttpResponse<String> response = send("PUT", "/product-types/vitamin", "a=%zz", "application/x-www-form-urlencoded");

		assertThat(response.headers().allValues("X-Content-Type-Options")).containsExactly("nosniff");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(415);
	}

	private HttpResponse<String> send(String method, String path, String json) throws Exception {
		return send(method, path, json, "application/json");
	}

	private HttpResponse<String> send(String method, String path, String json, String contentType) throws Exception {
		String port = environment.getRequiredProperty("local.server.port");
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path))
			.header("Content-Type", contentType)
			.header("If-Match", "\"0\"")
			.header("Authorization", "Bearer " + TestTokens.all())
			.method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
		return http.send(request.build(), BodyHandlers.ofString());
	}

	private static void assertValidationProblem(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
		assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
		assertThat(response.body()).contains("\"type\":\"/problems/validation\"");
	}

}
