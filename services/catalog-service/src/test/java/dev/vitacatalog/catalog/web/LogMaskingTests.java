package dev.vitacatalog.catalog.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import dev.vitacatalog.catalog.TestcontainersConfiguration;

/**
 * The log-masking test promised in the Lab 0 journal: enforcement of the CLAUDE.md rule
 * "user input is masked before logging". Runs with the real logback-spring.xml (full Spring Boot
 * context) and checks what actually reaches the console. All values are synthetic.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class LogMaskingTests {

	private static final Logger log = LoggerFactory.getLogger(LogMaskingTests.class);

	private static final String SLUG = "synthetic-secret-slug";

	private static final String EMAIL = "jane.doe@example.com";

	private static final String PHONE = "202-555-0143";

	@Autowired
	ProblemHandler problemHandler;

	@Test
	void logMessagesAreMasked(CapturedOutput output) {
		log.warn("Rejected write for {} / {}: Key (slug)=({}) already exists.", EMAIL, PHONE, SLUG);

		assertThat(output.getOut()).contains("[email] / [phone]: Key (slug)=([masked]) already exists.")
			.doesNotContain(EMAIL, PHONE, SLUG);
	}

	@Test
	void unhandledExceptionIsLoggedWithMaskedStackTraceAndHiddenFromTheClient(CapturedOutput output) {
		var cause = new SQLException("ERROR: duplicate key value violates unique constraint \"some_new_constraint\"\n"
				+ "  Detail: Key (slug)=(" + SLUG + ") already exists. Reported by " + EMAIL);
		var ex = new DataIntegrityViolationException("could not execute statement; owner " + EMAIL, cause);

		var response = problemHandler.internal(ex);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(String.valueOf(response.getBody())).doesNotContain(SLUG, EMAIL);
		assertThat(output.getOut()).contains("Unhandled exception")
			.contains("DataIntegrityViolationException")
			.contains("Caused by: java.sql.SQLException")
			.contains("Key (slug)=([masked]) already exists")
			.contains("[email]")
			.doesNotContain(SLUG, EMAIL);
	}

}
