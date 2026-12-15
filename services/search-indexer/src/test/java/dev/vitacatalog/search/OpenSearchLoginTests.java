package dev.vitacatalog.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

class OpenSearchLoginTests {

	@Test
	void sendsTheLoginWithEveryCall() throws Exception {
		var authorization = new AtomicReference<String>();
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		server.start();
		var settings = new IndexerSettings(1, URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "indexer",
				"synthetic");
		var client = new OpenSearchConfig().openSearchClient(settings);
		try (var transport = client._transport()) {
			client.indices().exists(r -> r.index("products-1"));
		}
		finally {
			server.stop(0);
		}

		assertThat(authorization.get()).isEqualTo("Basic aW5kZXhlcjpzeW50aGV0aWM=");
		assertThat(settings.toString()).doesNotContain("synthetic");
	}

	@Test
	void refusesIncompleteSettings() {
		URI url = URI.create("http://localhost:9200");

		assertThatIllegalArgumentException().isThrownBy(() -> new IndexerSettings(1, url, "indexer", null));
		assertThatIllegalArgumentException().isThrownBy(() -> new IndexerSettings(1, null, null, null));
		assertThatIllegalArgumentException().isThrownBy(() -> new IndexerSettings(0, url, null, null));
	}

	@Test
	void sendsTheLoginOnlyOverHttps() {
		URI http = URI.create("http://search.example.com");

		assertThatIllegalArgumentException().isThrownBy(() -> new IndexerSettings(1, http, "indexer", "synthetic"))
			.withMessageContaining("https");
		assertThatNoException().isThrownBy(() -> new IndexerSettings(1, http, null, null));
		assertThatNoException().isThrownBy(
				() -> new IndexerSettings(1, URI.create("https://search.example.com"), "indexer", "synthetic"));
	}

}
