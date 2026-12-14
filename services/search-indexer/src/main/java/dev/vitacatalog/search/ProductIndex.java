package dev.vitacatalog.search;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import jakarta.annotation.PreDestroy;

import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.VersionType;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.opensearch.client.opensearch.generic.Requests;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The OpenSearch index of this instance's generation, and the alias that searches use (ADR 0014).
 * Error messages from OpenSearch can quote field values, so only their type and status leave this class.
 */
@Component
class ProductIndex {

	static final String ALIAS = "products";

	private static final String PREFIX = "products-";

	/**
	 * @param product empty to remove it
	 * @param version the Kafka offset: higher means newer, because a product stays in one partition
	 */
	record Change(String productId, long version, Optional<ProductDocument> product) {
	}

	/** A change that OpenSearch refused, by its position in the list. */
	record Refusal(int position, String reason) {
	}

	private final OpenSearchClient client;

	private final int generation;

	private final String name;

	/** What the index is created with, including a hash of the layout that {@link #hasOurLayout} looks for. */
	private final String definition;

	private final String layout;

	ProductIndex(OpenSearchClient client, IndexerSettings settings, JsonMapper json) throws IOException {
		this.client = client;
		this.generation = settings.generation();
		this.name = PREFIX + generation;
		var root = (ObjectNode) json
			.readTree(new ClassPathResource("products-index.json").getContentAsString(StandardCharsets.UTF_8));
		this.layout = hash(root.toString());
		((ObjectNode) root.get("mappings")).putObject("_meta").put("layout", layout);
		this.definition = root.toString();
	}

	@PreDestroy
	void close() throws IOException {
		client._transport().close();
	}

	boolean exists() throws IOException {
		return client.indices().exists(r -> r.index(name)).value();
	}

	void create() throws IOException {
		try (var response = client.generic()
			.execute(Requests.builder().method("PUT").endpoint("/" + name).json(definition).build())) {
			// 400 is also the answer if another instance was faster. The next check finds its index.
			if (response.getStatus() != 200) {
				throw new IOException("Creating the index " + name + " failed with status " + response.getStatus());
			}
		}
	}

	/** False if the index was created from another version of products-index.json. */
	boolean hasOurLayout() throws IOException {
		var meta = client.indices().getMapping(r -> r.index(name)).get(name).mappings().meta().get("layout");
		return meta != null && layout.equals(meta.to(String.class));
	}

	/** Applies the changes in order. A change that is older than what the index has is ignored. */
	Optional<Refusal> apply(List<Change> changes) throws IOException {
		if (changes.isEmpty()) {
			return Optional.empty();
		}
		var request = new BulkRequest.Builder().index(name);
		for (Change change : changes) {
			request.operations(op -> change.product().isPresent()
					? op.index(i -> i.id(change.productId())
						.version(change.version())
						.versionType(VersionType.External)
						.document(change.product().get()))
					: op.delete(d -> d.id(change.productId())
						.version(change.version())
						.versionType(VersionType.External)));
		}
		List<BulkResponseItem> results = client.bulk(request.build()).items();
		for (int i = 0; i < results.size(); i++) {
			BulkResponseItem result = results.get(i);
			// 409: the index has this version or a newer one.
			if (result.error() != null && result.status() != 409) {
				return Optional.of(new Refusal(i, result.error().type() + ", status " + result.status()));
			}
		}
		return Optional.empty();
	}

	/** The generation that searches use now. */
	OptionalInt servedGeneration() throws IOException {
		if (!client.indices().existsAlias(r -> r.name(ALIAS)).value()) {
			return OptionalInt.empty();
		}
		return client.indices()
			.getAlias(r -> r.name(ALIAS))
			.result()
			.keySet()
			.stream()
			.mapToInt(index -> Integer.parseInt(index.substring(PREFIX.length())))
			.max();
	}

	/** Lets searches use this index instead of the previous one, in one step. */
	void serve() throws IOException {
		client.indices().refresh(r -> r.index(name));
		client.indices()
			.updateAliases(r -> r.actions(a -> a.remove(x -> x.index(PREFIX + "*").alias(ALIAS).mustExist(false)))
				.actions(a -> a.add(x -> x.index(name).alias(ALIAS))));
	}

	int generation() {
		return generation;
	}

	String name() {
		return name;
	}

	private static String hash(String text) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest, 0, 8);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
