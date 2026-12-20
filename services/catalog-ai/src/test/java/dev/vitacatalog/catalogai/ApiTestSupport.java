package dev.vitacatalog.catalogai;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.UnsupportedEncodingException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Base for HTTP-level tests. The real clients talk to fake servers, so no test needs credentials or costs money.
 * The database is a real PostgreSQL. All test data is synthetic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestDatabase.class)
public abstract class ApiTestSupport {

	protected static final String API = "/api/v1";

	protected static final FakeServer catalog = new FakeServer();

	protected static final FakeServer claude = new FakeServer();

	protected static final FakeServer search = new FakeServer();

	static final Path catalogToken = temporaryFile("catalog-token");

	static final Path searchToken = temporaryFile("search-token");

	@Autowired
	protected MockMvcTester mvc;

	@Autowired
	protected JdbcTemplate db;

	@DynamicPropertySource
	static void settings(DynamicPropertyRegistry registry) {
		registry.add("spring.security.oauth2.resourceserver.jwt.public-key-location",
				() -> write(temporaryFile("public-key"), TestTokens.publicKeyPem()).toUri().toString());
		registry.add("catalog-ai.catalog.base-url", catalog::uri);
		registry.add("catalog-ai.catalog.token-file", catalogToken::toString);
		registry.add("catalog-ai.claude.fake-server", claude::uri);
		registry.add("catalog-ai.search.base-url", search::uri);
		registry.add("catalog-ai.search.token-file", searchToken::toString);
		// Tests start the collector themselves.
		registry.add("catalog-ai.backfill.collect-interval", () -> "1d");
	}

	@BeforeEach
	void resetServersAndDatabase() {
		db.execute("TRUNCATE backfill_job CASCADE");
		write(catalogToken, "synthetic-catalog-token\n");
		write(searchToken, "synthetic-search-token\n");
		catalog.reset();
		claude.reset();
		search.reset();
		Samples.vitamin(catalog);
		claude.answer(Samples.MESSAGES, 200, Samples.findings());
		claude.answer(Samples.BATCHES, 200, Samples.batch());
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

	static Path write(Path file, String text) {
		try {
			return Files.writeString(file, text);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	static Path temporaryFile(String name) {
		try {
			Path file = Files.createTempFile(name, null);
			file.toFile().deleteOnExit();
			return file;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
