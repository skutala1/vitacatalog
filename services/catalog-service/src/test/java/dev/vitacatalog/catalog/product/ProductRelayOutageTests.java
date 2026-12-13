package dev.vitacatalog.catalog.product;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import dev.vitacatalog.catalog.ApiTestSupport;

/** ADR 0011: without Kafka the API keeps working, changes wait, and nothing about them reaches the log. */
@TestPropertySource(properties = { "catalog.relay.enabled=true", "catalog.relay.interval=1h",
		"spring.kafka.bootstrap-servers=127.0.0.1:1", "spring.kafka.admin.operation-timeout=2s",
		"spring.kafka.producer.properties.max.block.ms=500" })
@ExtendWith(OutputCaptureExtension.class)
class ProductRelayOutageTests extends ApiTestSupport {

	@Autowired
	ProductRelay relay;

	@Autowired
	ProductOutboxRepository outbox;

	@Test
	void changesWaitWhenTheTopicCannotBeChecked(CapturedOutput output) {
		createProduct();

		relay.publishWaiting();

		assertThat(outbox.count()).isEqualTo(1);
		assertThat(output.getAll()).contains("Changes waiting: 1.").doesNotContain("synthetic-secret");
	}

	@Test
	void changesWaitWhenSendingFails(CapturedOutput output) {
		createProduct();
		// As if Kafka went away after the topic was checked.
		ReflectionTestUtils.setField(relay, "topicReady", true);

		relay.publishWaiting();

		assertThat(outbox.count()).isEqualTo(1);
		assertThat(output.getAll()).contains("Changes waiting: 1.").doesNotContain("synthetic-secret");
	}

	@AfterEach
	void topicIsUncheckedAgain() {
		ReflectionTestUtils.setField(relay, "topicReady", false);
	}

	private void createProduct() {
		created(API + "/product-types", "{\"code\":\"vitamin\",\"name\":\"Vitamin\",\"attributes\":[]}");
		created(API + "/products", """
				{"slug":"synthetic-secret","name":"synthetic-secret","brand":"Vitacat Basics","productType":"vitamin",
				 "form":"tablet"}""");
	}

}
