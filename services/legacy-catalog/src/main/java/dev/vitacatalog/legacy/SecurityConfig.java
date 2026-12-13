package dev.vitacatalog.legacy;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.firewall.StrictHttpFirewall;

/** Not part of the mess (ADR 0008): public reads, a login for /admin, everything else refused. CSRF protection stays on. */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	private static final String[] PUBLIC = { "/", "/products", "/products/*", "/api/products", "/api/products/*",
			"/legacy.css" };

	@Bean
	SecurityFilterChain pages(HttpSecurity http) throws Exception {
		return http
			.authorizeHttpRequests(requests -> requests
				// The original request was already checked; this only lets its error page and its view through.
				.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.FORWARD).permitAll()
				.requestMatchers(HttpMethod.GET, PUBLIC).permitAll()
				.requestMatchers(HttpMethod.HEAD, PUBLIC).permitAll()
				.requestMatchers("/admin/**").hasRole("ADMIN")
				.anyRequest().denyAll())
			.formLogin(Customizer.withDefaults())
			.logout(logout -> logout.logoutSuccessUrl("/products"))
			.headers(headers -> headers
				.contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'; frame-ancestors 'none'")))
			.build();
	}

	/** PostgreSQL can't store NUL characters. Refuse them with 400 here instead of failing with 500 later. */
	@Bean
	StrictHttpFirewall httpFirewall() {
		var firewall = new StrictHttpFirewall();
		firewall.setAllowedParameterValues(value -> value == null || value.indexOf('\0') < 0);
		return firewall;
	}

}
