package dev.vitacatalog.catalog.product;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

/** The relay to Kafka (ADR 0011). {@code catalog.relay.enabled=false} is for tests and scans that run without Kafka. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "catalog.relay.enabled", matchIfMissing = true)
@EnableScheduling
class ProductRelayConfig {

	@Bean
	ProductRelay productRelay(ProductStateReader reader, ProductOutboxRepository outbox, KafkaTemplate<String, byte[]> kafka,
			KafkaAdmin admin, JsonMapper json, PlatformTransactionManager transactions) {
		return new ProductRelay(reader, outbox, kafka, admin, json, new TransactionTemplate(transactions));
	}

	@Bean
	NewTopic productsTopic() {
		return TopicBuilder.name(ProductRelay.TOPIC)
			.partitions(3)
			.compact()
			.config(TopicConfig.MAX_MESSAGE_BYTES_CONFIG, "5242880") // as max.request.size in application.yml
			.build();
	}

	/** Logs nothing: Spring's default writes an error with key and payload per message. ProductRelay reports failures. */
	@Bean
	ProducerListener<Object, Object> producerListener() {
		return new ProducerListener<>() {
		};
	}

}
