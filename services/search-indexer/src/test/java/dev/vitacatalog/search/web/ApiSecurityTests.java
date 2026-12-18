package dev.vitacatalog.search.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yaml.snakeyaml.Yaml;

import dev.vitacatalog.search.TestTokens;

/** Access control (ADR 0007) with really signed tokens. A fake controller stands in for the search. */
@WebMvcTest(ApiSecurityTests.Fake.class)
@Import({ ApiSecurityTests.Fake.class, SecurityConfig.class, SecurityProblems.class })
class ApiSecurityTests {

	private static final String PRODUCTS = "/api/v1/products";

	private static final String SOURCES = PRODUCTS + "/01a270cf-0000-7000-8000-000000000001/question-sources";

	@RestController
	static class Fake {

		@GetMapping("/products")
		String products() {
			return "reached";
		}

		@GetMapping("/products/{productId}/question-sources")
		String sources() {
			return "reached";
		}

	}

	@Autowired
	MockMvcTester mvc;

	/** If this fails, the rules in SecurityConfig and the tests below have to change too. */
	@Test
	@SuppressWarnings("unchecked")
	void theSpecHasTwoReadOperations() throws IOException {
		Map<String, Object> spec;
		try (InputStream in = getClass().getResourceAsStream("/openapi/search-api.yaml")) {
			spec = new Yaml().load(in);
		}
		assertThat(spec.get("servers")).isEqualTo(List.of(Map.of("url", ApiWebConfig.BASE_PATH)));
		var paths = (Map<String, Map<String, Map<String, Object>>>) spec.get("paths");
		assertThat(paths).containsOnlyKeys("/products", "/products/{productId}/question-sources");
		paths.values().forEach(operations -> {
			assertThat(operations).containsOnlyKeys("get");
			assertThat(operations.get("get")).containsEntry("security", List.of(Map.of("oauth2", List.of("catalog:read"))));
		});
	}

	@Test
	void theReadScopeOpensTheSearch() {
		assertThat(send(HttpMethod.GET, PRODUCTS, TestTokens.read())).hasStatus(HttpStatus.OK).hasBodyTextEqualTo("reached");
		assertThat(send(HttpMethod.GET, SOURCES, TestTokens.read())).hasStatus(HttpStatus.OK).hasBodyTextEqualTo("reached");
	}

	@Test
	void withoutATokenTheAnswerIs401() {
		assertUnauthenticated(send(HttpMethod.GET, PRODUCTS, null), "Bearer");
		assertUnauthenticated(send(HttpMethod.GET, SOURCES, null), "Bearer");
	}

	@ParameterizedTest
	@ValueSource(strings = { PRODUCTS, SOURCES })
	void otherScopesAreNotEnough(String path) {
		MvcTestResult result = send(HttpMethod.GET, path, TestTokens.withScope("catalog:write catalog:admin"));

		assertProblem(result, HttpStatus.FORBIDDEN, "forbidden");
		assertThat(result).hasHeader("WWW-Authenticate", "Bearer error=\"insufficient_scope\"");
	}

	static Stream<String> badTokens() {
		Instant later = Instant.now().plusSeconds(3600);
		String scope = "catalog:read";
		return Stream.of("not-a-token",
				TestTokens.token(scope, "catalog-service", later, TestTokens.trustedKey()),
				TestTokens.token(scope, TestTokens.AUDIENCE, Instant.now().minusSeconds(3600), TestTokens.trustedKey()),
				TestTokens.token(scope, TestTokens.AUDIENCE, later, TestTokens.newKeyPair()),
				// {"alg":"none"} with the claims of a valid token and no signature
				"eyJhbGciOiJub25lIn0." + TestTokens.read().split("\\.")[1] + ".");
	}

	/** Malformed, for another service, expired, signed with another key, unsigned. */
	@ParameterizedTest
	@MethodSource("badTokens")
	void badTokensAreRefused(String token) {
		assertUnauthenticated(send(HttpMethod.GET, PRODUCTS, token), "Bearer error=\"invalid_token\"");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/", "/error", "/actuator/health", "/api/v2/products" })
	void pathsOutsideTheApiAreClosed(String path) {
		assertUnauthenticated(send(HttpMethod.GET, path, null), "Bearer");
		assertProblem(send(HttpMethod.GET, path, TestTokens.read()), HttpStatus.FORBIDDEN, "forbidden");
	}

	@ParameterizedTest
	@ValueSource(strings = { "POST", "PUT", "DELETE" })
	void nothingCanBeWritten(String method) {
		assertProblem(send(HttpMethod.valueOf(method), PRODUCTS, TestTokens.read()), HttpStatus.FORBIDDEN, "forbidden");
		assertProblem(send(HttpMethod.valueOf(method), SOURCES, TestTokens.read()), HttpStatus.FORBIDDEN, "forbidden");
	}

	private MvcTestResult send(HttpMethod method, String path, String token) {
		var request = mvc.method(method).uri(path);
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return request.exchange();
	}

	private static void assertUnauthenticated(MvcTestResult result, String challenge) {
		assertProblem(result, HttpStatus.UNAUTHORIZED, "unauthenticated");
		assertThat(result).hasHeader("WWW-Authenticate", challenge).hasHeader("X-Content-Type-Options", "nosniff");
	}

	private static void assertProblem(MvcTestResult result, HttpStatus status, String type) {
		assertThat(result).hasStatus(status).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("/problems/" + type);
	}

}
