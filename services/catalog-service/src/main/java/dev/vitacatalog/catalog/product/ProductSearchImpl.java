package dev.vitacatalog.catalog.product;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

/**
 * Native SQL because of {@code text[] @>} (dietary tags) and the row comparison used for keyset
 * pagination. Every value is a bound parameter; only fixed SQL fragments are concatenated.
 * Uses the indexes from V1: {@code (created_at DESC, id DESC)}, product type, brand and the GIN index on tags.
 */
class ProductSearchImpl implements ProductSearch {

	private final EntityManager em;

	ProductSearchImpl(EntityManager em) {
		this.em = em;
	}

	@Override
	@SuppressWarnings("unchecked")
	public List<ProductEntity> search(Filter filter, After after, int limit) {
		List<String> where = new ArrayList<>();
		Map<String, Object> params = new LinkedHashMap<>();
		if (filter.slug() != null) {
			where.add("p.slug = :slug");
			params.put("slug", filter.slug());
		}
		if (filter.productTypeCode() != null) {
			where.add("p.product_type_code = :type");
			params.put("type", filter.productTypeCode());
		}
		if (filter.brand() != null) {
			where.add("p.brand = :brand");
			params.put("brand", filter.brand());
		}
		if (filter.form() != null) {
			where.add("p.form = :form");
			params.put("form", filter.form().dbValue());
		}
		if (filter.dietaryTags() != null && !filter.dietaryTags().isEmpty()) {
			where.add("p.dietary_tags @> CAST(:tags AS text[])");
			// Array literal from enum values only, e.g. {vegan,gluten_free}; still sent as a parameter.
			params.put("tags", filter.dietaryTags().stream().map(DietaryTag::dbValue).collect(Collectors.joining(",", "{", "}")));
		}
		if (filter.lifecycleState() != null) {
			where.add("p.lifecycle_state = :state");
			params.put("state", filter.lifecycleState().dbValue());
		}
		if (after != null) {
			where.add("(p.created_at, p.id) < (:afterCreatedAt, :afterId)");
			params.put("afterCreatedAt", after.createdAt());
			params.put("afterId", after.id());
		}

		String sql = "SELECT p.* FROM product p" + (where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where))
				+ " ORDER BY p.created_at DESC, p.id DESC LIMIT :limit";
		Query query = em.createNativeQuery(sql, ProductEntity.class);
		params.forEach(query::setParameter);
		query.setParameter("limit", limit);
		return query.getResultList();
	}

}
