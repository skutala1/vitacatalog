package dev.vitacatalog.legacy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

/** The one account, {@code admin} (ADR 0008). Without a usable password the service doesn't start. */
@Configuration(proxyBeanMethods = false)
class AdminAccount {

	static final int MIN_PASSWORD_LENGTH = 12;

	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	@Bean
	UserDetailsService accounts(@Value("${legacy.admin.password}") String password, PasswordEncoder encoder) {
		if (password.strip().length() < MIN_PASSWORD_LENGTH) {
			throw new IllegalStateException(
					"LEGACY_ADMIN_PASSWORD needs at least " + MIN_PASSWORD_LENGTH + " characters");
		}
		return new InMemoryUserDetailsManager(
				User.withUsername("admin").password(encoder.encode(password)).roles("ADMIN").build());
	}

}
