package dev.vitacatalog.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/**
 * Failures stop, they don't skip, and the log says where but never what (ADR 0014). In this order, with its own Kafka:
 * a message that can't be processed blocks its partition for good, so each of the later tests gives up one.
 */
@DirtiesContext
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "spring.application.name=failure-tests") // its own context, and so its own Kafka
class FailureTests extends IndexerTestSupport {

	private static final String INDEX = "products-1";

	private static final String SECRET = "synthetic-secret";

	@Autowired
	ProductIndex index;

	@Test
	@Order(1)
	void messagesWaitWhileOpenSearchIsDown(CapturedOutput output) {
		String before = newId();
		String during = newId();
		send(before, product(before, "Before", "active"));
		awaitName(INDEX, before, "Before");

		openSearch.getDockerClient().pauseContainerCmd(openSearch.getContainerId()).exec();
		try {
			send(during, product(during, SECRET, "active"));
			await().atMost(Duration.ofSeconds(60)).until(() -> output.getAll().contains("OpenSearch can't be used"));
		}
		finally {
			openSearch.getDockerClient().unpauseContainerCmd(openSearch.getContainerId()).exec();
		}

		awaitName(INDEX, during, SECRET);
		assertThat(output.getAll()).doesNotContain(SECRET);
	}

	@Test
	@Order(2)
	void anUnreadableMessageStopsOnlyItsPartition(CapturedOutput output) throws Exception {
		String before = newId();
		String broken = newId();
		String after = newId();
		String elsewhere = newId();
		send(0, before, product(before, "Before", "active"));
		// Valid JSON without a lifecycle state: it must not count as "not active".
		send(0, before, product(before, SECRET, "active").replace("lifecycleState", "renamed"));
		send(0, broken, "{\"id\":\"" + SECRET + "\"");
		send(0, after, product(after, "After", "active"));
		await().atMost(Duration.ofSeconds(60))
			.until(() -> output.getAll().contains("unreadable message, IllegalArgumentException"));
		send(1, elsewhere, product(elsewhere, "Elsewhere", "active"));

		awaitName(INDEX, elsewhere, "Elsewhere");
		assertThat(document(INDEX, before)).containsEntry("name", "Before");
		assertThat(document(INDEX, after)).isNull();
		assertThat(output.getAll()).contains("Stopped at catalog.products.v1-0, offset ").doesNotContain(SECRET);
	}

	@Test
	@Order(3)
	void aRefusedMessageStopsItsPartition(CapturedOutput output) throws Exception {
		String before = newId();
		String refused = newId();
		String after = newId();
		send(1, before, product(before, "Before", "active"));
		// OpenSearch can't store such a long brand, and quotes its beginning in the error.
		send(1, refused, product(refused, "Refused", "active").replace("Vitacat Basics", SECRET.repeat(3_000)));
		send(1, after, product(after, "After", "active"));

		await().atMost(Duration.ofSeconds(60)).until(() -> output.getAll().contains("refused by OpenSearch"));

		awaitName(INDEX, before, "Before");
		assertThat(document(INDEX, refused)).isNull();
		assertThat(output.getAll()).contains("Stopped at catalog.products.v1-1, offset ")
			// OpenSearch's explanation quotes the value as a list of bytes.
			.doesNotContain(SECRET, "immense term", "115, 121, 110");
	}

	/** Partitions 0 and 1 are blocked, so this rebuild can't finish. */
	@Test
	@Order(4)
	void searchesKeepTheOldIndexUntilTheNewOneHasCaughtUp() throws Exception {
		String id = newId();
		send(2, id, product(id, "Third", "active"));
		awaitName(INDEX, id, "Third");
		assertThat(index.servedGeneration()).hasValue(1);

		try (var newer = instance(2)) {
			awaitName("products-2", id, "Third");
			newer.getBean(IndexLifecycle.class).check();

			assertThat(index.servedGeneration()).hasValue(1);
		}
	}

}
