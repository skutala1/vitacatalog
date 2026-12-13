package dev.vitacatalog.catalogai.logging;

import java.util.regex.Pattern;

/**
 * Backstop masking for log output (CLAUDE.md: user input is masked before logging).
 * <p>
 * The first defense is that the service never logs label text, request parameters or Claude's answers. This class
 * catches what slips through anyway: access tokens, API keys, email addresses and phone numbers. Other label text
 * can't be recognized by pattern, which is why the first defense matters.
 */
public final class LogMasker {

	/** A signed token (JWT): base64url header and claims, which both start with <code>{"</code>, and the signature. */
	private static final Pattern JWT = Pattern.compile("eyJ[\\w-]+\\.eyJ[\\w-]+\\.[\\w-]*");

	/** Anthropic API keys and OAuth tokens. */
	private static final Pattern ANTHROPIC_KEY = Pattern.compile("sk-ant-[\\w-]+");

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
		String result = JWT.matcher(text).replaceAll("[token]");
		result = ANTHROPIC_KEY.matcher(result).replaceAll("[key]");
		result = EMAIL.matcher(result).replaceAll("[email]");
		result = PHONE_NANP.matcher(result).replaceAll("[phone]");
		return PHONE_INTERNATIONAL.matcher(result).replaceAll("[phone]");
	}

}
