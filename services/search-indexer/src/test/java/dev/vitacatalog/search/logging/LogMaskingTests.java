package dev.vitacatalog.search.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LogFile;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;

/** The backstop from CLAUDE.md ("user input is masked before logging"), with the real logback-spring.xml. */
@ExtendWith(OutputCaptureExtension.class)
class LogMaskingTests {

	@Test
	void messagesAndStackTracesAreMasked(CapturedOutput output) {
		LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
		logging.beforeInitialize();
		logging.initialize(new LoggingInitializationContext(new MockEnvironment()), null, (LogFile) null);

		LoggerFactory.getLogger(getClass())
			.warn("jane.doe@example.com / 202-555-0143 / SKU VC-000123-120",
					new IllegalStateException("outer", new IllegalArgumentException("inner jane.doe@example.com")));

		assertThat(output.getOut()).contains("[email] / [phone] / SKU VC-000123-120", "inner [email]")
			.doesNotContain("jane.doe@example.com", "202-555-0143");
	}

}
