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
	}

	/** Not the default one, which would print the password. */
	@Override
	public String toString() {
		return "IndexerSettings[generation=" + generation + "]";
	}

}
