package dev.vitacatalog.catalog.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;

import com.jayway.jsonpath.JsonPath;

import dev.vitacatalog.catalog.ApiTestSupport;

/**
 * ADR 0011 from the API to a real Kafka. The schedule is off here (one hour): each test says when the relay runs.
 * The topic is shared, so tests only look at their own product. All data is synthetic.
 */
@Import(ProductRelayTests.KafkaConfiguration.class)
@TestPropertySource(properties = { "catalog.relay.enabled=true", "catalog.relay.interval=1h",
		"spring.kafka.producer.properties.request.timeout.ms=1000",
		"spring.kafka.producer.properties.delivery.timeout.ms=3000" })
@ExtendWith(OutputCaptureExtension.class)
class ProductRelayTests extends ApiTestSupport {

	@TestConfiguration(proxyBeanMethods = false)
	static class KafkaConfiguration {

		/** Keep the version in step with infra/compose.yaml. */
		@Bean
		@ServiceConnection
		KafkaContainer kafka() {
			return new KafkaContainer("apache/kafka:4.4.0").withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");
		}

	}

	private static final String PRODUCTS = API + "/products";

	private static final String PRODUCT = """
			{"slug":"first-product","name":"%s","brand":"Vitacat Basics","productType":"vitamin","form":"tablet",
			 "dietaryTags":["vegan"],"attributes":{"origin":"synthetic"}}""";

	@Autowired
	ProductRelay relay;

	@Autowired
	KafkaContainer kafka;

	@Autowired
	TransactionTemplate transaction;

	@Autowired
	ProductOutboxRepository outbox;

	private String id;

	@BeforeEach
	void product() {
		created(API + "/attribute-definitions", """
				{"code":"origin","dataType":"string","level":"product","label":"Origin","filterable":false,"searchable":false}""");
		created(API + "/product-types", """
				{"code":"vitamin","name":"Vitamin","attributes":[{"attributeCode":"origin","required":false}]}""");
		id = read(created(PRODUCTS, PRODUCT.formatted("First")), "$.id");
	}

	@Test
	void publishesTheProductWithItsVariantsAndEmptiesTheOutbox() {
		String variantId = read(created(PRODUCTS + "/" + id + "/variants", """
				{"sku":"VC-FIRST","packQuantity":60.5,"packUnit":"g"}"""), "$.id");

		relay.publishWaiting();

		assertThat(outbox.count()).isZero();
		// Two changes, one message: only the current state counts.
		List<String> messages = messages();
		assertThat(messages).hasSize(1);
		Map<String, Object> state = JsonPath.read(messages.getFirst(), "$");
		assertThat(state).containsEntry("id", id)
			.containsEntry("slug", "first-product")
			.containsEntry("name", "First")
			.containsEntry("description", null)
			.containsEntry("brand", "Vitacat Basics")
			.containsEntry("productType", "vitamin")
			.containsEntry("form", "tablet")
			.containsEntry("dietaryTags", List.of("vegan"))
			.containsEntry("attributes", Map.of("origin", "synthetic"))
			.containsEntry("lifecycleState", "draft")
			.containsEntry("version", 0)
			.containsEntry("createdAt", read(get(PRODUCTS + "/" + id), "$.createdAt"));
		Map<String, Object> variant = JsonPath.read(messages.getFirst(), "$.variants[0]");
		assertThat(variant).containsEntry("id", variantId)
			.containsEntry("sku", "VC-FIRST")
			.containsEntry("packQuantity", 60.5)
			.containsEntry("packUnit", "g")
			.containsEntry("lifecycleState", "draft");
	}

	@Test
	void laterChangesFollowInOrderAndADeletedProductHasNoValue() {
		relay.publishWaiting();
		assertThat(put(PRODUCTS + "/" + id, PRODUCT.formatted("Second"), "\"0\"")).hasStatusOk();
		relay.publishWaiting();
		assertThat(delete(PRODUCTS + "/" + id, "\"1\"")).hasStatus2xxSuccessful();
		relay.publishWaiting();

		List<String> messages = messages();

		assertThat(messages).hasSize(3);
		assertThat(messages.get(0)).contains("\"name\":\"First\"");
		assertThat(messages.get(1)).contains("\"name\":\"Second\"");
		assertThat(messages.get(2)).isNull();
	}

	@Test
	void moreThanOneBatchIsPublishedInOneRun() {
		jdbc.update("INSERT INTO product_outbox (product_id) SELECT uuidv7() FROM generate_series(1, 250)");

		relay.publishWaiting();

		assertThat(outbox.count()).isZero();
	}

	@Test
	void waitsWhileAnotherInstanceIsPublishing() {
		transaction.executeWithoutResult(status -> {
			assertThat(outbox.tryLock(ProductRelay.LOCK)).isTrue();
			Thread other = Thread.ofPlatform().start(relay::publishWaiting);
			try {
				assertThat(other.join(Duration.ofSeconds(30))).isTrue();
			}
			catch (InterruptedException ex) {
				throw new IllegalStateException(ex);
			}
		});
		assertThat(outbox.count()).isEqualTo(1);

		relay.publishWaiting();

		assertThat(outbox.count()).isZero();
	}

	/** The outbox rows may only go once Kafka has confirmed, and a failed message must not be logged. */
	@Test
	void changesWaitWhenKafkaStopsAnswering(CapturedOutput output) {
		relay.publishWaiting();
		assertThat(put(PRODUCTS + "/" + id, PRODUCT.formatted("Second"), "\"0\"")).hasStatusOk();

		kafka.getDockerClient().pauseContainerCmd(kafka.getContainerId()).exec();
		try {
			relay.publishWaiting();
		}
		finally {
			kafka.getDockerClient().unpauseContainerCmd(kafka.getContainerId()).exec();
		}

		assertThat(outbox.count()).isEqualTo(1);
		assertThat(output.getAll()).contains("Changes waiting: 1.").doesNotContain("payload=", "Second");

		relay.publishWaiting();

		assertThat(outbox.count()).isZero();
		assertThat(messages().getLast()).contains("\"name\":\"Second\"");
	}

	@Test
	void theTopicIsCompacted() throws Exception {
		relay.publishWaiting();

		var topic = new ConfigResource(ConfigResource.Type.TOPIC, ProductRelay.TOPIC);
		try (Admin admin = Admin.create(Map.of("bootstrap.servers", kafka.getBootstrapServers()))) {
			assertThat(admin.describeConfigs(List.of(topic)).all().get().get(topic).get("cleanup.policy").value())
				.isEqualTo("compact");
		}
	}

	/** This test's messages, oldest first. A product always goes to the same partition, so their order is certain. */
	private List<String> messages() {
		Map<String, Object> config = Map.of("bootstrap.servers", kafka.getBootstrapServers());
		List<String> found = new ArrayList<>();
		try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
			List<TopicPartition> partitions = consumer.partitionsFor(ProductRelay.TOPIC)
				.stream()
				.map(p -> new TopicPartition(p.topic(), p.partition()))
				.toList();
			consumer.assign(partitions);
			consumer.seekToBeginning(partitions);
			Map<TopicPartition, Long> ends = consumer.endOffsets(partitions);
			while (partitions.stream().anyMatch(p -> consumer.position(p) < ends.get(p))) {
				for (ConsumerRecord<String, String> message : consumer.poll(Duration.ofMillis(200))) {
					if (message.key().equals(UUID.fromString(id).toString())) {
						found.add(message.value());
					}
				}
			}
		}
		return found;
	}

}
