package dev.vitacatalog.catalogai.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.yaml.snakeyaml.Yaml;

import dev.vitacatalog.catalogai.ApiTestSupport;
import dev.vitacatalog.catalogai.TestTokens;

/** Access control (ADR 0007), checked for every operation in the spec with really signed tokens. */
class ApiSecurityTests extends ApiTestSupport {

	private static final Set<String> SCOPES = Set.of("catalog:read", "catalog:write", "catalog:admin");

	record Operation(HttpMethod method, String path, String scope) {
	}

	/** Every operation in the spec. Fails if one doesn't list exactly one known scope. */
	@SuppressWarnings("unchecked")
	static List<Operation> operations() throws IOException {
		Map<String, Object> spec;
		try (InputStream in = ApiSecurityTests.class.getResourceAsStream("/openapi/catalog-ai-api.yaml")) {
			spec = new Yaml().load(in);
		}
		List<Operation> found = new ArrayList<>();
		((Map<String, Map<String, Object>>) spec.get("paths")).forEach((path, item) -> item.forEach((method, value) -> {
			if (method.equals("parameters")) {
				return;
			}
			var security = (List<Map<String, List<String>>>) ((Map<String, Object>) value).get("security");
			assertThat(security).as("security of %s %s", method, path).hasSize(1);
			assertThat(security.getFirst()).containsOnlyKeys("oauth2");
			List<String> scopes = security.getFirst().get("oauth2");
			assertThat(scopes).hasSize(1).isSubsetOf(SCOPES);
			found.add(new Operation(HttpMethod.valueOf(method.toUpperCase()),
					API + path.replaceAll("\\{\\w+Id}", "00000000-0000-0000-0000-000000000000").replaceAll("\\{\\w+}", "nothing"),
					scopes.getFirst()));
		}));
		assertThat(found).isNotEmpty();
		return found;
	}

	@ParameterizedTest
	@MethodSource("operations")
	void withoutATokenTheAnswerIs401(Operation operation) {
		assertUnauthenticated(send(operation, null), "Bearer");
	}

	@ParameterizedTest
	@MethodSource("operations")
	void onlyTheScopeInTheSpecOpensTheOperation(Operation operation) {
		String others = String.join(" ", SCOPES.stream().filter(scope -> !scope.equals(operation.scope())).toList());

		MvcTestResult refused = send(operation, TestTokens.withScope(others));
		assertProblem(refused, HttpStatus.FORBIDDEN, "forbidden");
		assertThat(refused).hasHeader("WWW-Authenticate", "Bearer error=\"insufficient_scope\"");

		// Past access control the answer depends on the (empty) request: 400.
		assertThat(send(operation, TestTokens.withScope(operation.scope())).getResponse().getStatus())
			.isNotIn(401, 403, 500);
	}

	static Stream<String> badTokens() {
		Instant later = Instant.now().plusSeconds(3600);
		String scope = "catalog:write";
		String valid = TestTokens.withScope(scope);
		return Stream.of(
				"not-a-token",
				TestTokens.token(scope, "another-service", later, TestTokens.trustedKey()),
				TestTokens.token(scope, TestTokens.AUDIENCE, Instant.now().minusSeconds(3600), TestTokens.trustedKey()),
				TestTokens.token(scope, TestTokens.AUDIENCE, later, TestTokens.newKeyPair()),
				// {"alg":"none"} with the claims of a valid token and no signature
				"eyJhbGciOiJub25lIn0." + valid.split("\\.")[1] + ".");
	}

	/** Malformed, for another service, expired, signed with another key, unsigned. */
	@ParameterizedTest
	@MethodSource("badTokens")
	void badTokensAreRefused(String token) {
		assertUnauthenticated(send(new Operation(HttpMethod.POST, API + "/attribute-suggestions", null), token),
				"Bearer error=\"invalid_token\"");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/", "/error", "/actuator/health", "/api/v1/products", "/api/v1/attribute-suggestions" })
	void pathsOutsideTheApiAreClosed(String path) {
		Operation get = new Operation(HttpMethod.GET, path, null);
		assertUnauthenticated(send(get, null), "Bearer");
		assertProblem(send(get, TestTokens.withScope("catalog:read catalog:write catalog:admin")), HttpStatus.FORBIDDEN, "forbidden");
	}

	@Test
	void aTokenInTheQueryStringIsIgnored() {
		String path = API + "/attribute-suggestions?access_token=" + TestTokens.withScope("catalog:read catalog:write catalog:admin");
		assertThat(send(new Operation(HttpMethod.POST, path, null), null)).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	/** Spring Security's firewall refuses these before access control and before Spring MVC. */
	@ParameterizedTest
	@ValueSource(strings = { "//synthetic-path", "/synthetic;synthetic-path=1" })
	void suspiciousPathsAreAValidationProblemThatDoesNotEchoThePath(String path) {
		MvcTestResult result = mvc.get().uri(URI.create(API + path)).exchange();

		assertProblem(result, HttpStatus.BAD_REQUEST, "validation");
		assertThat(body(result)).doesNotContain("synthetic-path");
	}

	private MvcTestResult send(Operation operation, String token) {
		var request = mvc.method(operation.method()).uri(operation.path()).contentType(MediaType.APPLICATION_JSON);
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return request.exchange();
	}

	private static void assertUnauthenticated(MvcTestResult result, String challenge) {
		assertProblem(result, HttpStatus.UNAUTHORIZED, "unauthenticated");
		assertThat(result).hasHeader("WWW-Authenticate", challenge);
	}

}
