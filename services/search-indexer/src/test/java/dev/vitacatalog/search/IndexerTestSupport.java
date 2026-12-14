package dev.vitacatalog.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.opensearch.client.opensearch.OpenSearchClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;

/** Messages go in through Kafka, results are read from OpenSearch. All data is synthetic. */
@SpringBootTest(properties = { "search-indexer.generation=1", "search-indexer.check-interval=200ms" })
@AutoConfigureMockMvc
@Import(Backends.class)
abstract class IndexerTestSupport {

	@Autowired
	KafkaTemplate<String, String> kafka;

	@Autowired
	KafkaContainer kafkaContainer;

	@Autowired
	GenericContainer<?> openSearch;

	@Autowired
	OpenSearchClient client;

	static String newId() {
		return UUID.randomUUID().toString();
	}

	/** A message as catalog-events.yaml describes it, with one active and one draft variant. */
	static String product(String id, String name, String state) {
		return product(id, name, state, variant("VC-ACTIVE", "active") + "," + variant("VC-DRAFT", "draft"));
	}

	static String product(String id, String name, String state, String variants) {
		return """
				{"id":"%s","slug":"slug-1","name":"%s","description":"Synthetic text","brand":"Vitacat Basics",
				 "productType":"vitamin","form":"tablet","dietaryTags":["vegan"],"attributes":{"origin":"hidden-value"},
				 "lifecycleState":"%s","version":0,"createdAt":"2026-12-13T10:00:00Z","updatedAt":"2026-12-13T10:00:00Z",
				 "variants":[%s],"fieldOfALaterVersion":1}""".formatted(id, name, state, variants);
	}

	static String variant(String sku, String state) {
		return """
				{"id":"01a270cf-0000-7000-8000-000000000001","sku":"%s","packQuantity":60,"packUnit":"count",
				 "attributes":{"flavor":"hidden-value"},"lifecycleState":"%s","version":0,
				 "createdAt":"2026-12-13T10:00:00Z","updatedAt":"2026-12-13T10:00:00Z"}""".formatted(sku, state);
	}

	void send(String id, String message) {
		kafka.send(ProductListener.TOPIC, id, message).join();
	}

	void send(int partition, String id, String message) {
		kafka.send(ProductListener.TOPIC, partition, id, message).join();
	}

	/** The stored document, or null. */
	@SuppressWarnings("unchecked")
	Map<String, Object> document(String index, String id) throws IOException {
		return (Map<String, Object>) client.get(r -> r.index(index).id(id), Map.class).source();
	}

	void awaitName(String index, String id, String name) {
		// The index may not exist yet, or not be ready.
		await().atMost(Duration.ofSeconds(60))
			.ignoreExceptions()
			.untilAsserted(() -> assertThat(document(index, id)).isNotNull().containsEntry("name", name));
	}

	void awaitGone(String index, String id) {
		await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(document(index, id)).isNull());
	}

	/** Another instance, as during a deployment. */
	ConfigurableApplicationContext instance(int generation) {
		return new SpringApplicationBuilder(SearchIndexerApplication.class).run("--search-indexer.generation=" + generation,
				"--server.port=0", "--search-indexer.check-interval=200ms",
				"--search-indexer.opensearch-url=" + Backends.url(openSearch),
				"--spring.kafka.bootstrap-servers=" + kafkaContainer.getBootstrapServers());
	}

}
