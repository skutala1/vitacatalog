package dev.vitacatalog.catalog.web;

import java.util.regex.Pattern;

/**
 * Optimistic locking over HTTP: the ETag is the resource version as a strong entity tag ({@code "3"}),
 * and writes must send it back in {@code If-Match}.
 */
public final class ETags {

	private static final Pattern STRONG_VERSION_TAG = Pattern.compile("\"(\\d{1,18})\"");

	private ETags() {
	}

	public static String of(long version) {
		return "\"" + version + "\"";
	}

	/**
	 * Throws {@code stale-version} unless {@code ifMatch} names the current version. A malformed
	 * value can't match anything, so it is treated as stale as well.
	 */
	public static void requireMatch(String ifMatch, long currentVersion) {
		if (ifMatch == null || ifMatch.isBlank()) {
			throw new ApiException(ProblemType.PRECONDITION_REQUIRED, null);
		}
		var matcher = STRONG_VERSION_TAG.matcher(ifMatch.strip());
		if (!matcher.matches() || Long.parseLong(matcher.group(1)) != currentVersion) {
			throw new ApiException(ProblemType.STALE_VERSION, "Re-read the resource and retry");
		}
	}

}
