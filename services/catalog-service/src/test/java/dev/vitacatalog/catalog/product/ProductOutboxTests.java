package dev.vitacatalog.catalog.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.IllegalTransactionStateException;
import org.yaml.snakeyaml.Yaml;

import dev.vitacatalog.catalog.ApiTestSupport;

/** ADR 0011: every operation that changes a product or variant leaves a note in the outbox. All data is synthetic. */
class ProductOutboxTests extends ApiTestSupport {

	private static final String PRODUCTS = API + "/products";

	private static final String PRODUCT = """
			{"slug":"%s","name":"Synthetic","brand":"Vitacat Basics","productType":"vitamin","form":"tablet"}""";

	private static final String VARIANT = """
			{"sku":"%s","packQuantity":60,"packUnit":"count"}""";

	@Autowired
	ProductOutbox outbox;

	private String product;

	private String variant;

	/** A successful call of an operation, after the steps that make it possible. */
	private record Write(Runnable setup, Supplier<MvcTestResult> call) {

		Write(Supplier<MvcTestResult> call) {
			this(() -> { }, call);
		}

	}

	/** {@link #product} starts as a draft with the draft {@link #variant}. */
	private Write write(String operation) {
		return switch (operation) {
			case "createProduct" -> new Write(() -> post(PRODUCTS, PRODUCT.formatted("second-product")));
			case "updateProduct" -> new Write(() -> put(product, PRODUCT.formatted("renamed"), etag(product)));
			case "deleteProduct" -> new Write(() -> delete(product, etag(product)));
			case "activateProduct" -> new Write(this::activate);
			case "discontinueProduct" -> new Write(this::activate, this::discontinue);
			case "reactivateProduct" -> new Write(() -> {
				activate();
				discontinue();
			}, () -> transition(product, "reactivate", variantIds()));
			case "createVariant" -> new Write(() -> post(product + "/variants", VARIANT.formatted("VC-SECOND")));
			case "updateVariant" -> new Write(() -> put(variant, VARIANT.formatted("VC-RENAMED"), etag(variant)));
			case "deleteVariant" -> new Write(() -> delete(variant, etag(variant)));
			case "activateVariant" -> new Write(this::activateAndAddVariant, () -> transition(variant, "activate", null));
			case "discontinueVariant" -> new Write(() -> {
				activateAndAddVariant();
				transition(variant, "activate", null);
			}, () -> transition(variant, "discontinue", null));
			default -> throw new AssertionError("New operation in the spec: add how to call it here: " + operation);
		};
	}

	@BeforeEach
	void draftProductWithVariant() {
		created(API + "/product-types", "{\"code\":\"vitamin\",\"name\":\"Vitamin\",\"attributes\":[]}");
		product = PRODUCTS + "/" + read(created(PRODUCTS, PRODUCT.formatted("first-product")), "$.id");
		variant = addVariant("VC-FIRST");
	}

	/** Operations in the spec that change a product or variant. */
	@SuppressWarnings("unchecked")
	static Set<String> operations() throws IOException {
		Map<String, Object> spec;
		try (InputStream in = ProductOutboxTests.class.getResourceAsStream("/openapi/catalog-api.yaml")) {
			spec = new Yaml().load(in);
		}
		Set<String> found = new TreeSet<>();
		((Map<String, Map<String, Object>>) spec.get("paths")).forEach((path, item) -> item.forEach((method, value) -> {
			if (path.startsWith("/products") && !Set.of("get", "parameters").contains(method)) {
				found.add((String) ((Map<String, Object>) value).get("operationId"));
			}
		}));
		assertThat(found).hasSizeGreaterThan(10);
		return found;
	}

	@ParameterizedTest
	@MethodSource("operations")
	void everyWriteAddsTheProductToTheOutbox(String operation) {
		Write write = write(operation);
		write.setup().run();
		jdbc.execute("TRUNCATE product_outbox");

		MvcTestResult result = write.call().get();

		assertThat(result).as(body(result)).hasStatus2xxSuccessful();
		String changed = operation.equals("createProduct") ? read(result, "$.id") : product.substring(PRODUCTS.length() + 1);
		assertThat(outboxProducts()).containsExactly(UUID.fromString(changed));
	}

	@Test
	void refusedWritesAddNothing() {
		jdbc.execute("TRUNCATE product_outbox");

		assertProblem(put(product, PRODUCT.formatted("renamed"), "\"99\""), HttpStatus.PRECONDITION_FAILED, "stale-version");
		assertProblem(post(PRODUCTS, PRODUCT.formatted("first-product")), HttpStatus.CONFLICT, "slug-taken");
		assertProblem(transition(variant, "activate", null), HttpStatus.CONFLICT, "invalid-state");

		assertThat(outboxProducts()).isEmpty();
	}

	@Test
	void aNoteOutsideATransactionIsRefused() {
		assertThatThrownBy(() -> outbox.changed(UUID.randomUUID())).isInstanceOf(IllegalTransactionStateException.class);
	}

	// ---- helpers -------------------------------------------------------------------------------

	private MvcTestResult activate() {
		return transition(product, "activate", variantIds());
	}

	private MvcTestResult discontinue() {
		return transition(product, "discontinue", null);
	}

	/** The first variant is active afterwards, and {@link #variant} is a new draft. */
	private void activateAndAddVariant() {
		activate();
		variant = addVariant("VC-SECOND");
	}

	private String variantIds() {
		return "{\"variantIds\":[\"" + variant.substring(variant.lastIndexOf('/') + 1) + "\"]}";
	}

	private String addVariant(String sku) {
		return product + "/variants/" + read(created(product + "/variants", VARIANT.formatted(sku)), "$.id");
	}

	private MvcTestResult transition(String resource, String action, String json) {
		return post(resource + "/" + action, json, etag(resource));
	}

	private String etag(String resource) {
		return get(resource).getResponse().getHeader("ETag");
	}

	private List<UUID> outboxProducts() {
		return jdbc.queryForList("SELECT product_id FROM product_outbox ORDER BY id", UUID.class);
	}

}
