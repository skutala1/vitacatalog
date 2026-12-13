package dev.vitacatalog.catalogai.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;

import dev.vitacatalog.catalogai.ApiTestSupport;
import dev.vitacatalog.catalogai.TestTokens;

/** The backstop from CLAUDE.md ("user input is masked before logging"), with the real logback-spring.xml. */
@ExtendWith(OutputCaptureExtension.class)
class LogMaskingTests extends ApiTestSupport {

	private static final Logger log = LoggerFactory.getLogger(LogMaskingTests.class);

	private static final String EMAIL = "jane.doe@example.com";

	private static final String PHONE = "202-555-0143";

	private static final String KEY = "sk-ant-" + "synthetic-key_123";

	@Autowired
	ProblemHandler problemHandler;

	@Test
	void messagesAreMasked(CapturedOutput output) {
		String token = TestTokens.withScope("catalog:write");
		log.warn("{} / {} / +12025550143 / {} / {} / SKU VC-000123-120", EMAIL, PHONE, KEY, token);

		assertThat(output.getOut()).contains("[email] / [phone] / [phone] / [key] / [token] / SKU VC-000123-120")
			.doesNotContain(EMAIL, PHONE, KEY, token);
	}

	@Test
	void stackTracesAreMaskedAndHiddenFromTheClient(CapturedOutput output) {
		var response = problemHandler
			.internal(new IllegalStateException("outer " + KEY, new IllegalArgumentException("inner " + EMAIL)));

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(String.valueOf(response.getBody())).doesNotContain(KEY, EMAIL);
		assertThat(output.getOut()).contains("outer [key]", "Caused by: java.lang.IllegalArgumentException: inner [email]")
			.doesNotContain(KEY, EMAIL);
	}

}
