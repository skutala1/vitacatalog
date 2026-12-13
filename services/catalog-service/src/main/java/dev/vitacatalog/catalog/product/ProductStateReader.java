package dev.vitacatalog.catalog.product;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import dev.vitacatalog.catalog.event.model.ProductState;
import dev.vitacatalog.catalog.event.model.VariantState;

/** Reads what the relay has to publish next (ADR 0011). */
@Service
class ProductStateReader {

	/**
	 * @param rowIds the outbox rows this batch covers
	 * @param states product ID to current state, or to null if the product was deleted
	 */
	record Batch(List<Long> rowIds, Map<UUID, ProductState> states) {
	}

	private final ProductOutboxRepository outbox;

	private final ProductRepository products;

	private final VariantRepository variants;

	ProductStateReader(ProductOutboxRepository outbox, ProductRepository products, VariantRepository variants) {
		this.outbox = outbox;
		this.products = products;
		this.variants = variants;
	}

	/**
	 * Outbox rows and products come from one snapshot: whoever sees a note also sees the change it was saved with.
	 * A later change has a later note, so it can't be missed.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ, readOnly = true)
	public Batch next(int size) {
		List<ProductOutboxEntity> rows = outbox.findAllByOrderById(Limit.of(size));
		List<UUID> ids = rows.stream().map(ProductOutboxEntity::getProductId).distinct().toList();
		Map<UUID, ProductEntity> found = products.findAllById(ids)
			.stream()
			.collect(Collectors.toMap(ProductEntity::getId, Function.identity()));
		Map<UUID, List<VariantEntity>> foundVariants = variants.findByProductIdInOrderByCreatedAtAscIdAsc(ids)
			.stream()
			.collect(Collectors.groupingBy(VariantEntity::getProductId));

		Map<UUID, ProductState> states = new LinkedHashMap<>();
		for (UUID id : ids) {
			ProductEntity product = found.get(id);
			states.put(id, product == null ? null : state(product, foundVariants.getOrDefault(id, List.of())));
		}
		return new Batch(rows.stream().map(ProductOutboxEntity::getId).toList(), states);
	}

	private static ProductState state(ProductEntity e, List<VariantEntity> variants) {
		return new ProductState()
			.id(e.getId())
			.slug(e.getSlug())
			.name(e.getName())
			.description(e.getDescription())
			.brand(e.getBrand())
			.productType(e.getProductTypeCode())
			.form(e.getForm().dbValue())
			.dietaryTags(e.getDietaryTags().stream().map(DietaryTag::dbValue).toList())
			.attributes(new LinkedHashMap<>(e.getAttributes()))
			.lifecycleState(e.getLifecycleState().dbValue())
			.version(e.getVersion())
			.createdAt(e.getCreatedAt().atOffset(ZoneOffset.UTC))
			.updatedAt(e.getUpdatedAt().atOffset(ZoneOffset.UTC))
			.variants(new ArrayList<>(variants.stream().map(ProductStateReader::state).toList()));
	}

	private static VariantState state(VariantEntity e) {
		return new VariantState()
			.id(e.getId())
			.sku(e.getSku())
			.packQuantity(e.getPackQuantity())
			.packUnit(e.getPackUnit().dbValue())
			.servingsPerContainer(e.getServingsPerContainer())
			.attributes(new LinkedHashMap<>(e.getAttributes()))
			.lifecycleState(e.getLifecycleState().dbValue())
			.version(e.getVersion())
			.createdAt(e.getCreatedAt().atOffset(ZoneOffset.UTC))
			.updatedAt(e.getUpdatedAt().atOffset(ZoneOffset.UTC));
	}

}
