package dev.vitacatalog.catalogai.search;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import dev.vitacatalog.catalogai.search.client.ProductsApi;

/** The client interface is generated from search-indexer's own spec (ADR 0003). */
@Configuration(proxyBeanMethods = false)
class SearchClientConfig {

	/** What a bearer token can contain (RFC 6750). */
	private static final Pattern TOKEN = Pattern.compile("[\\w.~+/-]+=*");

	@Bean
	ProductsApi searchClient(RestClient.Builder builder, SearchSettings settings) {
		var requests = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).build());
		requests.setReadTimeout(settings.readTimeout());
		RestClient client = builder.clone()
			.baseUrl(settings.baseUrl().toString())
			.requestFactory(requests)
			.requestInterceptor((request, body, execution) -> {
				request.getHeaders().setBearerAuth(readToken(Path.of(settings.tokenFile())));
				return execution.execute(request, body);
			})
			.build();
		return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build().createClient(ProductsApi.class);
	}

	/** Checked here, because the HTTP client's error for an invalid header quotes it, and the file could hold any secret. */
	private static String readToken(Path file) throws IOException {
		String token = Files.readString(file).strip();
		if (!TOKEN.matcher(token).matches()) {
			throw new IOException("The search token file doesn't hold a token");
		}
		return token;
	}

}
