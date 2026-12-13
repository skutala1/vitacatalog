package dev.vitacatalog.catalogai.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ClaudeClientConfig {

	@Bean(destroyMethod = "close")
	AnthropicClient claude(ClaudeSettings settings) {
		var builder = AnthropicOkHttpClient.builder();
		if (settings.fakeServer() == null) {
			builder.fromEnv();
		}
		else {
			// Real credentials are never looked up here, so they can't reach the fake server.
			builder.baseUrl(settings.fakeServer().toString()).apiKey("not-a-real-key");
		}
		return builder.timeout(settings.timeout()).maxRetries(settings.maxRetries()).build();
	}

}
