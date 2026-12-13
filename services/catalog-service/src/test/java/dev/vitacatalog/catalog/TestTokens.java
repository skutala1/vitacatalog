package dev.vitacatalog.catalog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/**
 * Access tokens for tests, signed with a key that only exists while the tests run. The service checks them with its
 * real decoder: {@link TrustTestKey} (registered in META-INF/spring.factories) gives every test context the public key.
 */
public final class TestTokens {

	public static final String AUDIENCE = "catalog-service";

	private static final KeyPair TRUSTED = newKeyPair();

	private static final String ALL = withScope("catalog:read catalog:write catalog:admin");

	private TestTokens() {
	}

	/** A token that may call every operation. */
	public static String all() {
		return ALL;
	}

	public static String withScope(String scope) {
		return token(scope, AUDIENCE, Instant.now().plusSeconds(3600), TRUSTED);
	}

	public static String token(String scope, String audience, Instant expiresAt, KeyPair key) {
		var claims = new JWTClaimsSet.Builder().subject("synthetic-client")
			.audience(audience)
			.issueTime(Date.from(expiresAt.minusSeconds(3600)))
			.expirationTime(Date.from(expiresAt))
			.claim("scope", scope)
			.build();
		var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
		try {
			jwt.sign(new RSASSASigner(key.getPrivate()));
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
		return jwt.serialize();
	}

	public static KeyPair trustedKey() {
		return TRUSTED;
	}

	public static KeyPair newKeyPair() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			return generator.generateKeyPair();
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	static class TrustTestKey implements ApplicationContextInitializer<ConfigurableApplicationContext> {

		private static final String LOCATION = writePublicKey().toUri().toString();

		@Override
		public void initialize(ConfigurableApplicationContext context) {
			context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test-key",
					Map.of("spring.security.oauth2.resourceserver.jwt.public-key-location", LOCATION)));
		}

		private static Path writePublicKey() {
			String pem = "-----BEGIN PUBLIC KEY-----\n"
					+ Base64.getMimeEncoder().encodeToString(TRUSTED.getPublic().getEncoded())
					+ "\n-----END PUBLIC KEY-----\n";
			try {
				Path file = Files.createTempFile("catalog-test-key", ".pem");
				file.toFile().deleteOnExit();
				return Files.writeString(file, pem);
			}
			catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
		}

	}

}
