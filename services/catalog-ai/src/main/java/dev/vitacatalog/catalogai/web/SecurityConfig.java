package dev.vitacatalog.catalogai.web;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderInitializationException;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationEntryPointFailureHandler;

/**
 * Access control (ADR 0007): every request needs an access token with the scope that the spec lists for the
 * operation. {@code ApiSecurityTests} compares these rules with the spec, operation by operation.
 * <p>
 * Tokens are checked against {@code spring.security.oauth2.resourceserver.jwt.*}. Without an issuer or a key
 * there is no {@code JwtDecoder}, and the service doesn't start.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	private static final String READ = "SCOPE_catalog:read";

	private static final String WRITE = "SCOPE_catalog:write";

	@Bean
	SecurityFilterChain api(HttpSecurity http, JwtDecoder decoder, SecurityProblems problems) throws Exception {
		return http
			.authorizeHttpRequests(requests -> requests
				// Only the server itself can dispatch an error. Refusing it would replace the real status with a 401.
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers(HttpMethod.POST, ApiWebConfig.BASE_PATH + "/attribute-suggestions").hasAuthority(WRITE)
				.requestMatchers(HttpMethod.POST, ApiWebConfig.BASE_PATH + "/backfill-jobs").hasAuthority(WRITE)
				.requestMatchers(HttpMethod.GET, ApiWebConfig.BASE_PATH + "/backfill-jobs/{jobId}").hasAuthority(WRITE)
				.requestMatchers(HttpMethod.GET, ApiWebConfig.BASE_PATH + "/backfill-jobs/{jobId}/results").hasAuthority(WRITE)
				.requestMatchers(HttpMethod.PUT, ApiWebConfig.BASE_PATH + "/backfill-suggestions/{suggestionId}/decision")
				.hasAuthority(WRITE)
				// The public BFF's token can only read (ADR 0016, ADR 0017).
				.requestMatchers(HttpMethod.POST, ApiWebConfig.BASE_PATH + "/product-questions").hasAuthority(READ)
				.anyRequest().denyAll())
			.oauth2ResourceServer(server -> server.jwt(jwt -> jwt.decoder(reportingOutages(decoder)))
				.authenticationEntryPoint(problems)
				.accessDeniedHandler(problems)
				.withObjectPostProcessor(reportOutagesWith(problems)))
			.exceptionHandling(errors -> errors.authenticationEntryPoint(problems).accessDeniedHandler(problems))
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			// CSRF abuses credentials that browsers attach by themselves. The only credential here is a header.
			.csrf(AbstractHttpConfigurer::disable)
			.build();
	}

	/**
	 * The issuer's settings are fetched with the first token. If that fails, the exception isn't one that Spring
	 * Security treats as an authentication problem; a plain {@code JwtException} is.
	 */
	private static JwtDecoder reportingOutages(JwtDecoder decoder) {
		return token -> {
			try {
				return decoder.decode(token);
			}
			catch (JwtDecoderInitializationException ex) {
				throw new JwtException("The issuer's settings can't be fetched", ex);
			}
		};
	}

	/** By default an unreachable identity provider is rethrown and becomes a 500 outside our error format. */
	private static ObjectPostProcessor<BearerTokenAuthenticationFilter> reportOutagesWith(SecurityProblems problems) {
		var failureHandler = new AuthenticationEntryPointFailureHandler(problems);
		failureHandler.setRethrowAuthenticationServiceException(false);
		return new ObjectPostProcessor<>() {
			@Override
			public <O extends BearerTokenAuthenticationFilter> O postProcess(O filter) {
				filter.setAuthenticationFailureHandler(failureHandler);
				return filter;
			}
		};
	}

}
