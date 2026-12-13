package dev.vitacatalog.catalog.logging;

import java.util.regex.Pattern;

/**
 * Backstop masking for log output (CLAUDE.md: user input is masked before logging).
 * <p>
 * The first defense is that the service never logs request bodies, parameters or attribute values.
 * This class catches what slips through anyway, typically framework and database messages that quote
 * submitted data: PostgreSQL key, row and JSON details, access tokens, email addresses and phone numbers. Names and postal
 * addresses can't be recognized reliably by pattern, which is why the first defense matters.
 */
public final class LogMasker {

	static final String MASK = "[masked]";

	// Values are matched with [^\n], not a dot: a dot also stops at U+2028, U+2029 and U+0085, which values can contain.

	/** {@code Key (slug)=(value) already exists.} Greedy up to a known PostgreSQL suffix, so ')' in values can't end the match early. */
	private static final Pattern PG_KEY_WITH_SUFFIX = Pattern.compile(
			"Key \\(([^)]*)\\)=\\(([^\\n]*)\\)(?= already exists| is not present| is still referenced| conflicts with)");

	/** Any other {@code Key (col)=(value)}: lazy, as a fallback. */
	private static final Pattern PG_KEY = Pattern.compile("Key \\(([^)]*)\\)=\\((?!\\[masked])([^\\n]*?)\\)");

	/** {@code Failing row contains (id, slug, name, ...).} The whole row is user data. */
	private static final Pattern PG_FAILING_ROW = Pattern.compile("Failing row contains \\((?!\\[masked])([^\\n]*)\\)");

	/** {@code JSON data, line 1: {"origin":"value...}: PostgreSQL quotes the document that JSONB rejected. */
	private static final Pattern PG_JSON_DATA = Pattern.compile("JSON data, line (\\d+): [^\\n]*");

	/** A signed token (JWT): base64url header and claims, which both start with <code>{"</code>, and the signature. */
	private static final Pattern JWT = Pattern.compile("eyJ[\\w-]+\\.eyJ[\\w-]+\\.[\\w-]*");

	private static final Pattern EMAIL = Pattern
		.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");

	/** North American forms: 202-555-0143, (202) 555-0143, +1 202 555 0143. Not inside SKUs, UUIDs or dates. */
	private static final Pattern PHONE_NANP = Pattern
		.compile("(?<![\\w+.-])(?:\\+?1[ .-]?)?(?:\\(\\d{3}\\) ?|\\d{3}[ .-])\\d{3}[ .-]\\d{4}(?![\\w.-])");

	/** International E.164-style: + and 8 to 15 digits. */
	private static final Pattern PHONE_INTERNATIONAL = Pattern.compile("(?<![\\w+.-])\\+\\d{8,15}(?![\\w.-])");

	private LogMasker() {
	}

	public static String mask(String text) {
		if (text == null || text.isEmpty()) {
			return text;
		}
		// In replacement strings only $ and \ are special, so the brackets need no escaping.
		String result = PG_KEY_WITH_SUFFIX.matcher(text).replaceAll("Key ($1)=(" + MASK + ")");
		result = PG_KEY.matcher(result).replaceAll("Key ($1)=(" + MASK + ")");
		result = PG_FAILING_ROW.matcher(result).replaceAll("Failing row contains (" + MASK + ")");
		result = PG_JSON_DATA.matcher(result).replaceAll("JSON data, line $1: " + MASK);
		result = JWT.matcher(result).replaceAll("[token]");
		result = EMAIL.matcher(result).replaceAll("[email]");
		result = PHONE_NANP.matcher(result).replaceAll("[phone]");
		result = PHONE_INTERNATIONAL.matcher(result).replaceAll("[phone]");
		return result;
	}

}
