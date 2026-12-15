package dev.vitacatalog.search;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Creates the index, starts reading, and lets searches use the index once it has caught up (ADR 0014). Every generation
 * has its own index and consumer group, so a new one reads the topic from the start while the old one keeps serving.
 */
@Component
class IndexLifecycle {

	private static final Logger log = LoggerFactory.getLogger(IndexLifecycle.class);

	private final ProductIndex index;

	private final KafkaListenerEndpointRegistry listeners;

	private final KafkaAdmin kafka;

	private final String group;

	/** Where the topic ended at the first look. Reaching a moving end could take for ever. */
	private Map<TopicPartition, Long> goal;

	IndexLifecycle(ProductIndex index, KafkaListenerEndpointRegistry listeners, KafkaAdmin kafka,
			@Value("${spring.kafka.consumer.group-id}") String group) {
		this.index = index;
		this.listeners = listeners;
		this.kafka = kafka;
		this.group = group;
	}

	/** Repeated, so that the service can start before OpenSearch and Kafka do. */
	@Scheduled(fixedDelayString = "${search-indexer.check-interval}")
	void check() {
		try {
			if (!listeners.getListenerContainer(ProductListener.ID).isRunning()) {
				prepareIndex();
				listeners.getListenerContainer(ProductListener.ID).start();
			}
			OptionalInt served = index.servedGeneration();
			// Never back to an older one: during a deployment, both generations run.
			if ((served.isEmpty() || served.getAsInt() < index.generation()) && caughtUp()) {
				index.serve();
				log.info("Searches now use the index {}.", index.name());
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		catch (IllegalStateException ex) {
			log.error(ex.getMessage());
		}
		catch (IOException | OpenSearchException | ExecutionException | TimeoutException ex) {
			Throwable cause = ex instanceof ExecutionException ? ex.getCause() : ex;
			log.warn("The index {} can't be checked ({}). Trying again.", index.name(), cause.getClass().getSimpleName());
		}
	}

	private void prepareIndex() throws IOException, InterruptedException, ExecutionException, TimeoutException {
		if (!index.exists()) {
			// The group would go on where it stopped, and the new index would miss everything before that.
			if (!committed().isEmpty()) {
				throw new IllegalStateException("The index " + index.name()
						+ " is gone, but its messages were already read. Raise search-indexer.generation to rebuild it.");
			}
			index.create();
		}
		if (!index.hasOurLayout()) {
			throw new IllegalStateException("The index " + index.name()
					+ " has another layout than products-index.json. Raise search-indexer.generation to rebuild it.");
		}
	}

	private boolean caughtUp() throws InterruptedException, ExecutionException, TimeoutException {
		if (goal == null) {
			goal = waitingMessages();
		}
		Map<TopicPartition, OffsetAndMetadata> committed = committed();
		return goal.entrySet()
			.stream()
			.allMatch(end -> committed.get(end.getKey()) != null
					&& committed.get(end.getKey()).offset() >= end.getValue());
	}

	/** The end of every partition that has messages. */
	private Map<TopicPartition, Long> waitingMessages() throws InterruptedException, ExecutionException, TimeoutException {
		try (Admin admin = Admin.create(kafka.getConfigurationProperties())) {
			var topic = admin.describeTopics(List.of(ProductListener.TOPIC))
				.allTopicNames()
				.get(10, TimeUnit.SECONDS)
				.get(ProductListener.TOPIC);
			Map<TopicPartition, OffsetSpec> latest = new HashMap<>();
			Map<TopicPartition, OffsetSpec> earliest = new HashMap<>();
			topic.partitions().forEach(p -> {
				latest.put(new TopicPartition(ProductListener.TOPIC, p.partition()), OffsetSpec.latest());
				earliest.put(new TopicPartition(ProductListener.TOPIC, p.partition()), OffsetSpec.earliest());
			});
			var starts = admin.listOffsets(earliest).all().get(10, TimeUnit.SECONDS);
			Map<TopicPartition, Long> ends = new HashMap<>();
			admin.listOffsets(latest).all().get(10, TimeUnit.SECONDS).forEach((partition, end) -> {
				if (end.offset() > starts.get(partition).offset()) {
					ends.put(partition, end.offset());
				}
			});
			return ends;
		}
	}

	private Map<TopicPartition, OffsetAndMetadata> committed()
			throws InterruptedException, ExecutionException, TimeoutException {
		try (Admin admin = Admin.create(kafka.getConfigurationProperties())) {
			return admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata().get(10, TimeUnit.SECONDS);
		}
	}

}
