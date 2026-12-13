package dev.vitacatalog.catalogai.claude;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param fakeServer only for tests and free local runs: requests go there, with a made-up key, instead of to Claude.
 * Has to be on this machine, so that a wrong setting can't send label text to a stranger
 */
@Validated
@ConfigurationProperties("catalog-ai.claude")
record ClaudeSettings(@NotBlank String model, @NotNull @Pattern(regexp = "low|medium|high|xhigh|max") String effort,
		@Min(1) long maxTokens, @NotNull Duration timeout, @Min(0) int maxRetries, URI fakeServer) {

	ClaudeSettings {
		if (fakeServer != null && !"127.0.0.1".equals(fakeServer.getHost())) {
			throw new IllegalArgumentException("catalog-ai.claude.fake-server must be on 127.0.0.1");
		}
	}

}
