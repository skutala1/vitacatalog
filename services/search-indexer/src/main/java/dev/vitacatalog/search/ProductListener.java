package dev.vitacatalog.search;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.BatchListenerFailedException;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import dev.vitacatalog.search.ProductIndex.Change;
import dev.vitacatalog.search.ProductIndex.Refusal;
import dev.vitacatalog.search.event.ProductState;

/**
 * Applies product messages to the index. Offsets are committed after OpenSearch has confirmed, so a message can be
 * applied twice but never be lost. At a message that fails, its partition stops and tries again (ADR 0014).
 * The log names the message's position and never a cause, because causes can quote its content.
 */
@Component
class ProductListener {

	static final String ID = "products";

	private static final Logger log = LoggerFactory.getLogger(ProductListener.class);

	static final String TOPIC = "catalog.products.v1";

	private final ProductIndex index;

	private final JsonMapper json;

	ProductListener(ProductIndex index, JsonMapper json) {
		this.index = index;
		this.json = json;
	}

	/** IndexLifecycle starts it once the index exists. */
	@KafkaListener(id = ID, groupId = "${spring.kafka.consumer.group-id}", topics = TOPIC, autoStartup = "false",
			batch = "true")
	void onMessages(List<ConsumerRecord<String, byte[]>> messages) {
		List<Change> changes = new ArrayList<>();
		String unreadable = null;
		for (var message : messages) {
			try {
				changes.add(change(message));
			}
			catch (RuntimeException ex) {
				unreadable = "unreadable message, " + ex.getClass().getSimpleName();
				break;
			}
		}
		// What comes before an unreadable message still counts.
		apply(changes, messages);
		if (unreadable != null) {
			throw failure(messages.get(changes.size()), unreadable);
		}
	}

	private void apply(List<Change> changes, List<ConsumerRecord<String, byte[]>> messages) {
		Optional<Refusal> refusal;
		try {
			refusal = index.apply(changes);
		}
		catch (IOException | RuntimeException ex) {
			throw failure(messages.getFirst(), "OpenSearch can't be used, " + ex.getClass().getSimpleName());
		}
		if (refusal.isPresent()) {
			throw failure(messages.get(refusal.get().position()), "refused by OpenSearch, " + refusal.get().reason());
		}
	}

	private Change change(ConsumerRecord<String, byte[]> message) {
		if (message.key() == null) {
			throw new IllegalArgumentException("No key");
		}
		if (message.value() == null) {
			return new Change(message.key(), message.offset(), Optional.empty());
		}
		ProductState state = json.readValue(message.value(), ProductState.class);
		// Without these, a broken message would look like a product that isn't active, and remove it.
		if (state == null || state.getLifecycleState() == null || state.getVariants() == null || state.getId() == null
				|| !state.getId().toString().equals(message.key())) {
			throw new IllegalArgumentException("Not a product state");
		}
		return new Change(message.key(), message.offset(), ProductDocument.of(state));
	}

	/** Logged here, because Spring tries again without a word. */
	private static BatchListenerFailedException failure(ConsumerRecord<?, ?> message, String reason) {
		log.error("Stopped at {}-{}, offset {}: {}. Trying again.", message.topic(), message.partition(), message.offset(),
				reason);
		return new BatchListenerFailedException(reason, message);
	}

}
