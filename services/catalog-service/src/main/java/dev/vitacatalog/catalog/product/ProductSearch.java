package dev.vitacatalog.catalog.product;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The product list query: optional filters combined with AND, newest first, keyset-paginated. */
public interface ProductSearch {

	/** Null fields don't filter. {@code dietaryTags}: the product must have every tag given. */
	record Filter(String slug, String productTypeCode, String brand, ProductForm form, Set<DietaryTag> dietaryTags,
			LifecycleState lifecycleState) {
	}

	/** Position after which the next page starts: the last row's sort key. */
	record After(Instant createdAt, UUID id) {
	}

	List<ProductEntity> search(Filter filter, After after, int limit);

}
