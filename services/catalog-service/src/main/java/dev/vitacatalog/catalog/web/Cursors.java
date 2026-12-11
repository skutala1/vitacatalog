package dev.vitacatalog.catalog.web;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/**
 * Opaque keyset-pagination cursors. The value is the sort key of the last item on a page,
 * base64url-encoded with a version prefix so the format can change later.
 */
public final class Cursors {

	private static final String PREFIX = "v1:";

	private Cursors() {
	}

	public static String encode(String lastKey) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString((PREFIX + lastKey).getBytes(StandardCharsets.UTF_8));
	}

	/** Returns the decoded key, null for no cursor, or throws a {@code validation} problem. */
	public static String decode(String cursor) {
		if (cursor == null || cursor.isEmpty()) {
			return null;
		}
		try {
			String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
			if (raw.startsWith(PREFIX) && raw.length() > PREFIX.length()) {
				return raw.substring(PREFIX.length());
			}
		}
		catch (IllegalArgumentException ex) {
			// fall through
		}
		throw ApiException.validation(List.of(ApiException.fieldError("/cursor", "invalid-cursor",
				"Use the nextCursor value from a previous page")));
	}

}
