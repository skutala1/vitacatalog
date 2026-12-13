package dev.vitacatalog.catalogai;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * Access tokens for tests, signed with a key that only exists while the tests run. The service checks them with its
 * real decoder, which {@link ApiTestSupport} gives the public key.
 */
public final class TestTokens {

	public static final String AUDIENCE = "catalog-ai";

	private static final KeyPair TRUSTED = newKeyPair();

	private TestTokens() {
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

	public static String publicKeyPem() {
		return "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder().encodeToString(TRUSTED.getPublic().getEncoded())
				+ "\n-----END PUBLIC KEY-----\n";
	}

}
