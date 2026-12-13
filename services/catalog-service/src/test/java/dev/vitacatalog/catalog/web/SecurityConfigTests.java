package dev.vitacatalog.catalog.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.Filter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import dev.vitacatalog.catalog.TestTokens;

/** ADR 0007: missing token settings or an unreachable identity provider must never leave the API open. */
class SecurityConfigTests {

	private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, SecurityAutoConfiguration.class,
				ServletWebSecurityAutoConfiguration.class, OAuth2ResourceServerAutoConfiguration.class))
		.withUserConfiguration(SecurityConfig.class, SecurityProblems.class);

	@Test
	void startsWithAnIssuer() {
		runner.withPropertyValues("spring.security.oauth2.resourceserver.jwt.issuer-uri=https://identity.example.com")
			.run(context -> assertThat(context).hasNotFailed());
	}

	@Test
	void doesNotStartWithoutAnIssuerOrKey() {
		runner.run(context -> assertThat(context).getFailure()
			.rootCause()
			.hasMessageContaining(JwtDecoder.class.getName()));
	}

	@Test
	void anUnreachableIdentityProviderIsA503() {
		runner.withPropertyValues("spring.security.oauth2.resourceserver.jwt.issuer-uri=http://127.0.0.1:1/idp")
			.run(context -> {
				var request = new MockHttpServletRequest("GET", "/api/v1/products");
				request.addHeader("Authorization", "Bearer " + TestTokens.all());
				var response = new MockHttpServletResponse();
				var controllers = new MockFilterChain();

				context.getBean("springSecurityFilterChain", Filter.class).doFilter(request, response, controllers);

				assertThat(response.getStatus()).isEqualTo(503);
				assertThat(response.getContentType()).isEqualTo("application/problem+json");
				assertThat(response.getContentAsString()).contains("/problems/token-check-unavailable");
				assertThat(controllers.getRequest()).as("request passed on to the controllers").isNull();
			});
	}

}
