package dev.vitacatalog.search;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import dev.vitacatalog.search.event.ProductState;
import dev.vitacatalog.search.event.VariantState;

/** A product in the index. The layout is in products-index.json; the document's ID is the product's. */
record ProductDocument(String slug, String name, String brand, String description, String productType, String form,
		List<String> dietaryTags, List<Variant> variants) {

	record Variant(String id, String sku, BigDecimal packQuantity, String packUnit) {
	}

	private static final String ACTIVE = "active";

	/** Empty if shoppers must not find the product: only active products with an active variant are sold. */
	static Optional<ProductDocument> of(ProductState state) {
		List<Variant> variants = state.getVariants()
			.stream()
			.filter(v -> ACTIVE.equals(v.getLifecycleState()))
			.map(ProductDocument::variant)
			.toList();
		if (!ACTIVE.equals(state.getLifecycleState()) || variants.isEmpty()) {
			return Optional.empty();
		}
		// Field by field: what isn't listed here, such as attributes, can't be found or shown.
		return Optional.of(new ProductDocument(state.getSlug(), state.getName(), state.getBrand(), state.getDescription(),
				state.getProductType(), state.getForm(), state.getDietaryTags(), variants));
	}

	private static Variant variant(VariantState v) {
		return new Variant(v.getId().toString(), v.getSku(), v.getPackQuantity(), v.getPackUnit());
	}

}
