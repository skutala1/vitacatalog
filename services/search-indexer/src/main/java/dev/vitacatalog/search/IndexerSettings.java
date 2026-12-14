package dev.vitacatalog.search;

import java.net.URI;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;

/**
 * @param generation number of the index this instance fills. Raising it rebuilds the index (ADR 0014).
 * @param username optional, together with the password
 */
@ConfigurationProperties("search-indexer")
public record IndexerSettings(int generation, URI opensearchUrl, String username, String password) {

	public IndexerSettings {
		Assert.isTrue(generation > 0, "search-indexer.generation must be 1 or higher");
		Assert.notNull(opensearchUrl, "search-indexer.opensearch-url is required");
		Assert.isTrue((username == null) == (password == null),
				"search-indexer.username and search-indexer.password belong together");
		Assert.isTrue(username == null || "https".equals(opensearchUrl.getScheme()) || isLocal(opensearchUrl),
				"search-indexer.opensearch-url must use https when there is a login");
	}

	private static boolean isLocal(URI url) {
		return "localhost".equals(url.getHost()) || "127.0.0.1".equals(url.getHost());
	}

	/** Not the default one, which would print the password. */
	@Override
	public String toString() {
		return "IndexerSettings[generation=" + generation + "]";
	}

}
