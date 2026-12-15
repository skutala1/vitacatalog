package dev.vitacatalog.search;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.message.BasicHeader;
import org.apache.hc.core5.util.Timeout;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class OpenSearchConfig {

	/**
	 * The transport isn't a bean: Spring would inspect its class, which refers to libraries that we don't have.
	 * ProductIndex closes it.
	 */
	@Bean
	OpenSearchClient openSearchClient(IndexerSettings settings) {
		var builder = ApacheHttpClient5TransportBuilder.builder(HttpHost.create(settings.opensearchUrl()))
			.setMapper(new JacksonJsonpMapper())
			.setConnectionConfigCallback(c -> c.setConnectTimeout(Timeout.ofSeconds(2)))
			.setRequestConfigCallback(c -> c.setResponseTimeout(Timeout.ofSeconds(20)));
		if (settings.username() != null) {
			byte[] login = (settings.username() + ":" + settings.password()).getBytes(StandardCharsets.UTF_8);
			builder.setDefaultHeaders(new Header[] {
					new BasicHeader("Authorization", "Basic " + Base64.getEncoder().encodeToString(login), true) });
		}
		return new OpenSearchClient(builder.build());
	}

}
