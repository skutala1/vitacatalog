package dev.vitacatalog.catalog.product;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import dev.vitacatalog.catalog.api.model.Product;
import dev.vitacatalog.catalog.api.model.Variant;
import dev.vitacatalog.catalog.web.ApiException;

/** Maps product entities to the generated API models, and API enums to domain enums. */
final class ProductMapper {

	private ProductMapper() {
	}

	static Product toApi(ProductEntity e) {
		return new Product()
			.id(e.getId())
			.slug(e.getSlug())
			.name(e.getName())
			.description(e.getDescription())
			.brand(e.getBrand())
			.productType(e.getProductTypeCode())
			.form(dev.vitacatalog.catalog.api.model.ProductForm.fromValue(e.getForm().dbValue()))
			.dietaryTags(e.getDietaryTags()
				.stream()
				.map(t -> dev.vitacatalog.catalog.api.model.DietaryTag.fromValue(t.dbValue()))
				.collect(Collectors.toCollection(LinkedHashSet::new)))
			.attributes(new LinkedHashMap<>(e.getAttributes()))
			.lifecycleState(toApi(e.getLifecycleState()))
			.version(e.getVersion())
			.createdAt(utc(e.getCreatedAt()))
			.updatedAt(utc(e.getUpdatedAt()));
	}

	static Variant toApi(VariantEntity e) {
		return new Variant()
			.id(e.getId())
			.productId(e.getProductId())
			.sku(e.getSku())
			.packQuantity(e.getPackQuantity())
			.packUnit(dev.vitacatalog.catalog.api.model.PackUnit.fromValue(e.getPackUnit().dbValue()))
			.servingsPerContainer(e.getServingsPerContainer())
			.attributes(new LinkedHashMap<>(e.getAttributes()))
			.lifecycleState(toApi(e.getLifecycleState()))
			.version(e.getVersion())
			.createdAt(utc(e.getCreatedAt()))
			.updatedAt(utc(e.getUpdatedAt()));
	}

	static ProductForm fromApi(dev.vitacatalog.catalog.api.model.ProductForm form) {
		return form == null ? null : ProductForm.fromDb(form.getValue());
	}

	static PackUnit fromApi(dev.vitacatalog.catalog.api.model.PackUnit unit) {
		return PackUnit.fromDb(unit.getValue());
	}

	static LifecycleState fromApi(dev.vitacatalog.catalog.api.model.LifecycleState state) {
		return state == null ? null : LifecycleState.fromDb(state.getValue());
	}

	static Set<DietaryTag> fromApi(Collection<dev.vitacatalog.catalog.api.model.DietaryTag> tags) {
		EnumSet<DietaryTag> result = EnumSet.noneOf(DietaryTag.class);
		if (tags != null) {
			for (var tag : tags) {
				if (tag == null) {
					// Spring binds a blank ?dietaryTag= among others to null. Bodies can't get here (ApiJsonConfig).
					throw ApiException.validation(List.of(ApiException.fieldError("/dietaryTag", "required", "Must not be blank")));
				}
				result.add(DietaryTag.fromDb(tag.getValue()));
			}
		}
		return result;
	}

	private static dev.vitacatalog.catalog.api.model.LifecycleState toApi(LifecycleState state) {
		return dev.vitacatalog.catalog.api.model.LifecycleState.fromValue(state.dbValue());
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

}
