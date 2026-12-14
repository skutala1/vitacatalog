package dev.vitacatalog.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.BatchListenerFailedException;

import tools.jackson.databind.json.JsonMapper;

class ProductListenerTests {

	/** Spring commits the offset of every message before the named one, so it has to be the first. */
	@Test
	void namesTheFirstMessageWhenOpenSearchCannotBeReached() throws Exception {
		var settings = new IndexerSettings(1, URI.create("http://127.0.0.1:1"), null, null);
		var json = JsonMapper.builder().build();
		var index = new ProductIndex(new OpenSearchConfig().openSearchClient(settings), settings, json);
		var messages = List.of(message(7), message(8));

		var failure = catchThrowableOfType(BatchListenerFailedException.class,
				() -> new ProductListener(index, json).onMessages(messages));

		// The reason matters: an unreadable first message would name the same record.
		assertThat(failure).isNotNull().hasMessageContaining("OpenSearch can't be used");
		assertThat(failure.getRecord()).isSameAs(messages.getFirst());
		index.close();
	}

	private static ConsumerRecord<String, byte[]> message(long offset) {
		String id = IndexerTestSupport.newId();
		return new ConsumerRecord<>(ProductListener.TOPIC, 0, offset, id,
				IndexerTestSupport.product(id, "First", "active").getBytes(StandardCharsets.UTF_8));
	}

}
