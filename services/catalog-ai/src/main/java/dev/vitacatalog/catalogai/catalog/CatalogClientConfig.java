package dev.vitacatalog.catalogai.catalog;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import dev.vitacatalog.catalogai.catalog.client.AttributeDefinitionsApi;
import dev.vitacatalog.catalogai.catalog.client.ProductTypesApi;

/** The client interfaces are generated from catalog-service's own spec (ADR 0003). */
@Configuration(proxyBeanMethods = false)
class CatalogClientConfig {

	/** What a bearer token can contain (RFC 6750). */
	private static final Pattern TOKEN = Pattern.compile("[\\w.~+/-]+=*");

	@Bean
	HttpServiceProxyFactory catalogClients(RestClient.Builder builder, CatalogSettings settings) {
		var requests = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(settings.connectTimeout()).build());
		requests.setReadTimeout(settings.readTimeout());
		RestClient client = builder.baseUrl(settings.baseUrl().toString())
			.requestFactory(requests)
			.requestInterceptor((request, body, execution) -> {
				request.getHeaders().setBearerAuth(readToken(Path.of(settings.tokenFile())));
				return execution.execute(request, body);
			})
			.build();
		// By default enums are sent by their Java name (status=ACTIVE). The generated ones have the spec's value in toString.
		var conversions = new DefaultFormattingConversionService();
		conversions.addConverter(Enum.class, String.class, Enum::toString);
		return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).conversionService(conversions).build();
	}

	/** Checked here, because the HTTP client's error for an invalid header quotes it, and the file could hold any secret. */
	private static String readToken(Path file) throws IOException {
		String token = Files.readString(file).strip();
		if (!TOKEN.matcher(token).matches()) {
			throw new IOException("The catalog token file doesn't hold a token");
		}
		return token;
	}

	@Bean
	ProductTypesApi productTypesClient(HttpServiceProxyFactory catalogClients) {
		return catalogClients.createClient(ProductTypesApi.class);
	}

	@Bean
	AttributeDefinitionsApi attributeDefinitionsClient(HttpServiceProxyFactory catalogClients) {
		return catalogClients.createClient(AttributeDefinitionsApi.class);
	}

}
