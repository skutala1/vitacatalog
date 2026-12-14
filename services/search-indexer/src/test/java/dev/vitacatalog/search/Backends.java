package dev.vitacatalog.search;

import java.time.Duration;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;

/** A real Kafka and OpenSearch. Keep the versions in step with infra/compose.yaml. */
@TestConfiguration(proxyBeanMethods = false)
class Backends {

	@Bean
	@ServiceConnection
	KafkaContainer kafka() {
		return new KafkaContainer("apache/kafka:4.4.0").withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");
	}

	@Bean
	GenericContainer<?> openSearch() {
		return new GenericContainer<>("opensearchproject/opensearch:3.10.1").withExposedPorts(9200)
			.withEnv("discovery.type", "single-node")
			.withEnv("DISABLE_SECURITY_PLUGIN", "true")
			.withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")
			.withEnv("OPENSEARCH_JAVA_OPTS", "-Xms512m -Xmx512m")
			.waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow")
				.forPort(9200)
				.withStartupTimeout(Duration.ofMinutes(3)));
	}

	@Bean
	DynamicPropertyRegistrar openSearchUrl(GenericContainer<?> openSearch) {
		return registry -> registry.add("search-indexer.opensearch-url", () -> url(openSearch));
	}

	/** As catalog-service creates it. */
	@Bean
	NewTopic productsTopic() {
		return TopicBuilder.name(ProductListener.TOPIC).partitions(3).compact().build();
	}

	static String url(GenericContainer<?> openSearch) {
		return "http://" + openSearch.getHost() + ":" + openSearch.getMappedPort(9200);
	}

}
