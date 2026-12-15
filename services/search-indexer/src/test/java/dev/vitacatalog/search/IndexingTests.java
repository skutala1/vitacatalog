package dev.vitacatalog.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;

import dev.vitacatalog.search.ProductIndex.Change;

/** What shoppers can find, and how an index is rebuilt (ADR 0014). */
@ExtendWith(OutputCaptureExtension.class)
class IndexingTests extends IndexerTestSupport {

	private static final String INDEX = "products-1";

	@Autowired
	ProductIndex index;

	@Autowired
	IndexLifecycle lifecycle;

	@Autowired
	KafkaListenerEndpointRegistry listeners;

	@Test
	void storesOnlyTheListedFieldsAndActiveVariants() throws Exception {
		String id = newId();
		send(id, product(id, "First", "active"));
		awaitName(INDEX, id, "First");

		assertThat(document(INDEX, id)).isEqualTo(Map.of("slug", "slug-1", "name", "First", "brand", "Vitacat Basics",
				"description", "Synthetic text", "productType", "vitamin", "form", "tablet", "dietaryTags", List.of("vegan"),
				"variants", List.of(Map.of("id", "01a270cf-0000-7000-8000-000000000001", "sku", "VC-ACTIVE", "packQuantity",
						60, "packUnit", "count"))));
	}

	@ParameterizedTest
	@ValueSource(strings = { "draft", "discontinued", "a-later-state" })
	void aProductThatIsNotActiveIsRemoved(String state) {
		String id = newId();
		send(id, product(id, "First", "active"));
		awaitName(INDEX, id, "First");

		send(id, product(id, "First", state));

		awaitGone(INDEX, id);
	}

	@Test
	void aProductWithoutAnActiveVariantIsRemoved() {
		String id = newId();
		send(id, product(id, "First", "active"));
		awaitName(INDEX, id, "First");

		send(id, product(id, "First", "active", variant("VC-GONE", "discontinued")));

		awaitGone(INDEX, id);
	}

	@Test
	void aDeletedProductIsRemoved() {
		String id = newId();
		send(id, product(id, "First", "active"));
		awaitName(INDEX, id, "First");

		send(id, null);

		awaitGone(INDEX, id);
	}

	@Test
	void aDraftNeverReachesTheIndex() throws Exception {
		String draft = newId();
		String next = newId();
		send(0, draft, product(draft, "Draft", "draft"));
		send(0, next, product(next, "Next", "active"));
		awaitName(INDEX, next, "Next");

		// Not even for a moment: a removed document would still have a version.
		assertThat(client.get(r -> r.index(INDEX).id(draft), Map.class).found()).isFalse();
		assertThat(document(INDEX, draft)).isNull();
	}

	@Test
	void anOlderMessageChangesNothing() throws Exception {
		String id = newId();
		awaitServed(1);
		assertThat(index.apply(List.of(new Change(id, 1_000_005, named("Newer"))))).isEmpty();

		assertThat(index.apply(List.of(new Change(id, 1_000_004, named("Older"))))).isEmpty();
		assertThat(document(INDEX, id)).containsEntry("name", "Newer");
		assertThat(index.apply(List.of(new Change(id, 1_000_004, Optional.empty())))).isEmpty();
		assertThat(document(INDEX, id)).containsEntry("name", "Newer");

		assertThat(index.apply(List.of(new Change(id, 1_000_006, Optional.empty())))).isEmpty();
		assertThat(index.apply(List.of(new Change(id, 1_000_005, named("Newer"))))).isEmpty();
		assertThat(document(INDEX, id)).isNull();
	}

	@Test
	void aNewGenerationRebuildsTheIndexAndTakesOver() throws Exception {
		String kept = newId();
		String stale = newId();
		send(kept, product(kept, "Kept", "active"));
		awaitName(INDEX, kept, "Kept");
		// As if this instance had missed a deletion.
		index.apply(List.of(new Change(stale, 1, named("Stale"))));
		awaitServed(1);

		try (var newer = instance(2)) {
			awaitServed(2);

			assertThat(document(ProductIndex.ALIAS, kept)).containsEntry("name", "Kept");
			assertThat(document(ProductIndex.ALIAS, stale)).isNull();
			// The old generation still runs, and must not take the alias back.
			lifecycle.check();
			assertThat(index.servedGeneration()).hasValue(2);
		}
		finally {
			index.serve();
		}
	}

	/** Otherwise, a message that fails would also hold up the partitions that share its thread. */
	@Test
	void everyPartitionHasItsOwnThread() {
		var listener = (ConcurrentMessageListenerContainer<?, ?>) listeners.getListenerContainer(ProductListener.ID);

		await().atMost(Duration.ofSeconds(60))
			.untilAsserted(() -> assertThat(listener.getContainers()).hasSize(3)
				.allSatisfy(thread -> assertThat(thread.getAssignedPartitions()).hasSize(1)));
	}

	@Test
	void aLostIndexIsNotFilledHalfway(CapturedOutput output) throws Exception {
		String id = newId();
		send(id, product(id, "First", "active"));
		try (var first = instance(3)) {
			awaitServed(3);
		}
		index.serve();
		client.indices().delete(r -> r.index("products-3"));

		try (var second = instance(3)) {
			await().atMost(Duration.ofSeconds(60))
				.until(() -> output.getAll().contains("The index products-3 is gone, but its messages were already read."));
			assertThat(client.indices().exists(r -> r.index("products-3")).value()).isFalse();
			assertThat(index.servedGeneration()).hasValue(1);
		}
	}

	@Test
	void anIndexWithAnotherLayoutIsNotUsed(CapturedOutput output) throws Exception {
		client.indices().create(r -> r.index("products-4").mappings(m -> m.meta(Map.of())));

		try (var instance = instance(4)) {
			await().atMost(Duration.ofSeconds(60))
				.until(() -> output.getAll().contains("The index products-4 has another layout"));
			client.indices().refresh(r -> r.index("products-4"));
			assertThat(client.count(r -> r.index("products-4")).count()).isZero();
		}
	}

	private void awaitServed(int generation) {
		await().atMost(Duration.ofSeconds(60))
			.untilAsserted(() -> assertThat(index.servedGeneration()).hasValue(generation));
	}

	private static Optional<ProductDocument> named(String name) {
		return Optional.of(new ProductDocument("slug-1", name, "Vitacat Basics", null, "vitamin", "tablet", List.of(),
				List.of()));
	}

}
