package dev.vitacatalog.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.UnsupportedEncodingException;

import org.junit.jupiter.api.BeforeEach;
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

import com.jayway.jsonpath.JsonPath;

/**
 * Base for HTTP-level tests against real PostgreSQL. Requests commit for real (no test transaction),
 * so all tables are emptied before each test. All test data is synthetic.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
public abstract class ApiTestSupport {

	protected static final String API = "/api/v1";

	@Autowired
	protected MockMvcTester mvc;

	@Autowired
	protected JdbcTemplate jdbc;

	@BeforeEach
	void emptyTables() {
		jdbc.execute("TRUNCATE product_outbox, variant, product, product_type_attribute, product_type, attribute_definition");
	}

	protected MvcTestResult get(String uri) {
		return send(mvc.get().uri(uri), null, null);
	}

	protected MvcTestResult post(String uri, String json) {
		return post(uri, json, null);
	}

	protected MvcTestResult post(String uri, String json, String ifMatch) {
		return send(mvc.post().uri(uri), json, ifMatch);
	}

	protected MvcTestResult put(String uri, String json, String ifMatch) {
		return send(mvc.put().uri(uri), json, ifMatch);
	}

	protected MvcTestResult delete(String uri, String ifMatch) {
		return send(mvc.delete().uri(uri), null, ifMatch);
	}

	/** POSTs and asserts 201; returns the response. */
	protected MvcTestResult created(String uri, String json) {
		MvcTestResult result = post(uri, json);
		assertThat(result).as(body(result)).hasStatus(HttpStatus.CREATED);
		return result;
	}

	protected static <T> T read(MvcTestResult result, String jsonPath) {
		return JsonPath.read(body(result), jsonPath);
	}

	protected static String body(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	protected static void assertProblem(MvcTestResult result, HttpStatus status, String type) {
		assertThat(result).as(body(result)).hasStatus(status);
		assertThat(result).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/" + type);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(status.value());
	}

	private static MvcTestResult send(MockMvcRequestBuilder request, String json, String ifMatch) {
		request.header("Authorization", "Bearer " + TestTokens.all());
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		if (ifMatch != null) {
			request.header("If-Match", ifMatch);
		}
		return request.exchange();
	}

}
