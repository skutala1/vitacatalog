package dev.vitacatalog.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import dev.vitacatalog.search.ProductSearch.Criteria;
import dev.vitacatalog.search.web.ApiException;
import dev.vitacatalog.search.web.ProblemType;

/** Searches while OpenSearch fails, with a fake one. Its error messages can quote the search text. */
@ExtendWith(OutputCaptureExtension.class)
class ProductSearchTests {

	private static final String SECRET = "synthetic-secret";

	private static final Criteria CRITERIA = new Criteria(SECRET, null, null, null, List.of());

	private HttpServer server;

	private ProductSearch search;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.start();
		URI url = URI.create("http://localhost:" + server.getAddress().getPort());
		search = new ProductSearch(new OpenSearchConfig().openSearchClient(new IndexerSettings(1, url, null, null)));
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	/** 404: there is no index yet. */
	@ParameterizedTest
	@ValueSource(ints = { 404, 429, 500, 503 })
	void anOutageIsReportedAsOne(int status, CapturedOutput output) {
		server.createContext("/", answer(status));

		assertUnavailable();
		assertThat(output.getAll()).contains("status " + status).doesNotContain(SECRET);
	}

	/** As a proxy in front of OpenSearch does. */
	@ParameterizedTest
	@ValueSource(ints = { 404, 502, 503 })
	void anAnswerThatIsNotFromOpenSearchIsAnOutage(int status, CapturedOutput output) {
		server.createContext("/", answer(status, "text/html", "<html>" + SECRET + "</html>"));

		assertUnavailable();
		assertThat(output.getAll()).contains("Products can't be searched").doesNotContain(SECRET);
	}

	@Test
	void aRefusedSearchIsOurBug() {
		server.createContext("/", answer(400));

		assertThatThrownBy(() -> search.search(CRITERIA, 0, 20)).isInstanceOf(IllegalStateException.class)
			.hasNoCause()
			.hasMessage("OpenSearch refused a search: a_reason, status 400");
	}

	@Test
	void anUnreachableOpenSearchIsAnOutage() {
		server.stop(0);

		assertUnavailable();
	}

	@Test
	@Timeout(30)
	void aShopperDoesNotWaitLong() {
		var done = new CountDownLatch(1);
		server.createContext("/", exchange -> {
			try {
				done.await();
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		});
		long start = System.nanoTime();
		try {
			assertUnavailable();
		}
		finally {
			done.countDown();
		}
		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(10));
	}

	private void assertUnavailable() {
		assertThatThrownBy(() -> search.search(CRITERIA, 0, 20)).isInstanceOfSatisfying(ApiException.class,
				ex -> assertThat(ex.type()).isEqualTo(ProblemType.SEARCH_UNAVAILABLE));
	}

	private static HttpHandler answer(int status) {
		return answer(status, "application/json", """
				{"error":{"type":"a_reason","reason":"%s"},"status":%d}""".formatted(SECRET, status));
	}

	private static HttpHandler answer(int status, String contentType, String content) {
		return exchange -> {
			exchange.getRequestBody().readAllBytes();
			byte[] body = content.getBytes();
			exchange.getResponseHeaders().set("Content-Type", contentType);
			exchange.sendResponseHeaders(status, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		};
	}

}
