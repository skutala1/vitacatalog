package dev.vitacatalog.catalog.product;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import dev.vitacatalog.catalog.event.model.ProductState;

/**
 * Publishes the products in the outbox to Kafka, then deletes their outbox rows (ADR 0011). If anything fails, the
 * rows stay and the next run tries again, so a message can be sent twice but never be lost.
 */
class ProductRelay {

	static final String TOPIC = "catalog.products.v1";

	/** Key of the PostgreSQL advisory lock that the publishing instance holds. Arbitrary, but it must never change. */
	static final long LOCK = 110_011L;

	private static final int BATCH_SIZE = 100;

	private static final Logger log = LoggerFactory.getLogger(ProductRelay.class);

	private final ProductStateReader reader;

	private final ProductOutboxRepository outbox;

	private final KafkaTemplate<String, byte[]> kafka;

	private final KafkaAdmin admin;

	private final JsonMapper json;

	private final TransactionTemplate transaction;

	private boolean topicReady;

	ProductRelay(ProductStateReader reader, ProductOutboxRepository outbox, KafkaTemplate<String, byte[]> kafka,
			KafkaAdmin admin, JsonMapper json, TransactionTemplate transaction) {
		this.reader = reader;
		this.outbox = outbox;
		this.kafka = kafka;
		this.admin = admin;
		this.json = json;
		this.transaction = transaction;
	}

	@Scheduled(fixedDelayString = "${catalog.relay.interval}", initialDelayString = "${catalog.relay.interval}")
	void publishWaiting() {
		try {
			while (publishBatch() == BATCH_SIZE) {
				// More may be waiting.
			}
		}
		catch (KafkaException | CompletionException ex) {
			// Only the exception's type: messages hold attribute values, which must not reach the log.
			Throwable cause = ex.getCause() == null ? ex : ex.getCause();
			log.warn("Publishing to Kafka failed ({}), will retry. Changes waiting: {}.", cause.getClass().getSimpleName(),
					outbox.count());
		}
	}

	/** Returns how many outbox rows were published. Zero if another instance is publishing. */
	private int publishBatch() {
		// This transaction only holds the lock and deletes the rows. The reader uses its own, which must start
		// after the lock is taken: an older snapshot could overwrite what another instance just published.
		return transaction.execute(status -> {
			if (!outbox.tryLock(LOCK)) {
				return 0;
			}
			ProductStateReader.Batch batch = reader.next(BATCH_SIZE);
			if (batch.rowIds().isEmpty()) {
				return 0;
			}
			ensureTopic();
			List<CompletableFuture<?>> sent = new ArrayList<>();
			batch.states().forEach((id, state) -> sent.add(kafka.send(TOPIC, id.toString(), bytes(state))));
			kafka.flush();
			CompletableFuture.allOf(sent.toArray(CompletableFuture[]::new)).join();
			outbox.deleteAllByIdInBatch(batch.rowIds());
			return batch.rowIds().size();
		});
	}

	/** Not at start-up, so that the service starts without Kafka. Kafka itself would create it uncompacted. */
	private void ensureTopic() {
		if (!topicReady) {
			topicReady = admin.initialize();
			if (!topicReady) {
				throw new KafkaException("The topic can't be checked or created");
			}
		}
	}

	/** A deleted product becomes a message without a value. */
	private byte[] bytes(ProductState state) {
		return state == null ? null : json.writeValueAsBytes(state);
	}

}
