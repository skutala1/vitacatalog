package dev.vitacatalog.catalogai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;

/** The local settings work, and missing ones stop the service from starting (ADR 0010). */
class StartupTests {

	/** With the real Claude client, which looks for credentials only when it is used. Nothing is sent here. */
	@Test
	void startsWithTheLocalProfile() {
		String key = ApiTestSupport.write(ApiTestSupport.temporaryFile("public-key"), TestTokens.publicKeyPem())
			.toUri()
			.toString();
		try (var context = new SpringApplicationBuilder(CatalogAiApplication.class, TestDatabase.class).profiles("local")
			.run("--server.port=0", "--spring.security.oauth2.resourceserver.jwt.public-key-location=" + key)) {
			assertThat(context.isRunning()).isTrue();
		}
	}

	@Test
	void theFakeClaudeHasToBeOnThisMachine() {
		assertThatThrownBy(() -> new SpringApplicationBuilder(CatalogAiApplication.class, TestDatabase.class).profiles("local")
			.run("--server.port=0", "--catalog-ai.claude.fake-server=https://claude.example.com"))
			.rootCause()
			.hasMessageContaining("must be on 127.0.0.1");
	}

	@Test
	void needsTheCatalogSettings() {
		assertThatThrownBy(() -> new SpringApplicationBuilder(CatalogAiApplication.class, TestDatabase.class).run("--server.port=0",
				"--spring.security.oauth2.resourceserver.jwt.issuer-uri=https://identity.example.com",
				"--catalog-ai.claude.fake-server=http://127.0.0.1:1"))
			.rootCause()
			.satisfies(ex -> assertThat(ex.toString()).contains("catalog-ai.catalog", "baseUrl", "tokenFile"));
	}

	@Test
	void needsTheSearchSettings() {
		assertThatThrownBy(() -> new SpringApplicationBuilder(CatalogAiApplication.class, TestDatabase.class).run("--server.port=0",
				"--spring.security.oauth2.resourceserver.jwt.issuer-uri=https://identity.example.com",
				"--catalog-ai.claude.fake-server=http://127.0.0.1:1", "--catalog-ai.catalog.base-url=http://127.0.0.1:1",
				"--catalog-ai.catalog.token-file=target/none"))
			.rootCause()
			.satisfies(ex -> assertThat(ex.toString()).contains("catalog-ai.search", "baseUrl", "tokenFile"));
	}

}
