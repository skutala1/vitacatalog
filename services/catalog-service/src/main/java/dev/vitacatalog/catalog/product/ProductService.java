package dev.vitacatalog.catalog.product;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.vitacatalog.catalog.api.model.ActivationRequest;
import dev.vitacatalog.catalog.api.model.FieldError;
import dev.vitacatalog.catalog.api.model.Product;
import dev.vitacatalog.catalog.api.model.ProductCreate;
import dev.vitacatalog.catalog.api.model.ProductPage;
import dev.vitacatalog.catalog.api.model.ProductUpdate;
import dev.vitacatalog.catalog.registry.AttributeLevel;
import dev.vitacatalog.catalog.web.ApiException;
import dev.vitacatalog.catalog.web.Cursors;
import dev.vitacatalog.catalog.web.ETags;
import dev.vitacatalog.catalog.web.ProblemType;

/** Products and their lifecycle: rules from docs/catalog-domain-model.md, "Product" and "Lifecycle". */
@Service
public class ProductService {

	private final ProductRepository products;

	private final VariantRepository variants;

	private final CatalogRules rules;

	private final ProductOutbox outbox;

	private final Clock clock;

	ProductService(ProductRepository products, VariantRepository variants, CatalogRules rules, ProductOutbox outbox,
			Clock clock) {
		this.products = products;
		this.variants = variants;
		this.rules = rules;
		this.outbox = outbox;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public ProductPage list(ProductSearch.Filter filter, int limit, String cursor) {
		List<ProductEntity> rows = products.search(filter, decodeCursor(cursor), limit + 1);
		boolean more = rows.size() > limit;
		List<ProductEntity> page = more ? rows.subList(0, limit) : rows;
		String next = null;
		if (more) {
			ProductEntity last = page.getLast();
			next = Cursors.encode(last.getCreatedAt() + "|" + last.getId());
		}
		return new ProductPage(page.stream().map(ProductMapper::toApi).toList()).nextCursor(next);
	}

	@Transactional(readOnly = true)
	public Product get(UUID id) {
		return ProductMapper.toApi(find(id));
	}

	@Transactional
	public Product create(ProductCreate request) {
		rules.requireUsableProductType(request.getProductType());
		if (products.existsBySlug(request.getSlug())) {
			throw new ApiException(ProblemType.SLUG_TAKEN, "Choose another slug");
		}
		Map<String, Object> attributes = attributes(request.getAttributes());
		rules.checkAttributes(request.getProductType(), AttributeLevel.PRODUCT, LifecycleState.DRAFT, attributes, Map.of());

		var product = new ProductEntity(now());
		product.edit(request.getSlug(), request.getName(), request.getDescription(), request.getBrand(),
				request.getProductType(), ProductMapper.fromApi(request.getForm()), ProductMapper.fromApi(request.getDietaryTags()),
				attributes, now());
		return saved(product);
	}

	@Transactional
	public Product update(UUID id, String ifMatch, ProductUpdate request) {
		ProductEntity product = findForUpdate(id);
		ETags.requireMatch(ifMatch, product.getVersion());

		boolean slugChanged = !request.getSlug().equals(product.getSlug());
		boolean typeChanged = !request.getProductType().equals(product.getProductTypeCode());
		if (product.getLifecycleState() != LifecycleState.DRAFT && (slugChanged || typeChanged)) {
			List<FieldError> immutable = new ArrayList<>();
			if (slugChanged) {
				immutable.add(ApiException.fieldError("/slug", "field-immutable", "Only changeable while draft"));
			}
			if (typeChanged) {
				immutable.add(ApiException.fieldError("/productType", "field-immutable", "Only changeable while draft"));
			}
			throw new ApiException(ProblemType.FIELD_IMMUTABLE, null, immutable);
		}
		if (typeChanged) {
			rules.requireUsableProductType(request.getProductType());
		}
		if (slugChanged && products.existsBySlug(request.getSlug())) {
			throw new ApiException(ProblemType.SLUG_TAKEN, "Choose another slug");
		}
		Map<String, Object> attributes = attributes(request.getAttributes());
		rules.checkAttributes(request.getProductType(), AttributeLevel.PRODUCT, product.getLifecycleState(), attributes,
				product.getAttributes());

		product.edit(request.getSlug(), request.getName(), request.getDescription(), request.getBrand(),
				request.getProductType(), ProductMapper.fromApi(request.getForm()), ProductMapper.fromApi(request.getDietaryTags()),
				attributes, now());
		return saved(product);
	}

	/** Only drafts, together with their variants (all draft: an active variant never belongs to a draft product). */
	@Transactional
	public void delete(UUID id, String ifMatch) {
		ProductEntity product = findForUpdate(id);
		ETags.requireMatch(ifMatch, product.getVersion());
		if (product.getLifecycleState() != LifecycleState.DRAFT) {
			throw new ApiException(ProblemType.NOT_DELETABLE, "Discontinue the product instead");
		}
		variants.deleteAll(variants.findByProductIdOrderByCreatedAtAscIdAsc(id));
		variants.flush();
		products.delete(product);
		outbox.changed(id);
	}

	@Transactional
	public Product activate(UUID id, String ifMatch, ActivationRequest request) {
		ProductEntity product = findForUpdate(id);
		ETags.requireMatch(ifMatch, product.getVersion());
		requireState(product, LifecycleState.DRAFT, "Only draft products can be activated");
		Collection<UUID> variantIds = request == null || request.getVariantIds() == null ? List.of() : request.getVariantIds();
		return transitionToActive(product, variantIds, EnumSet.of(LifecycleState.DRAFT));
	}

	/** Same checks as activation, against the type's current attribute list. Variants are named explicitly. */
	@Transactional
	public Product reactivate(UUID id, String ifMatch, ActivationRequest request) {
		if (request.getVariantIds() == null || request.getVariantIds().isEmpty()) {
			throw ApiException.validation(List.of(ApiException.fieldError("/variantIds", "required",
					"Name at least one variant to reactivate with the product")));
		}
		ProductEntity product = findForUpdate(id);
		ETags.requireMatch(ifMatch, product.getVersion());
		requireState(product, LifecycleState.DISCONTINUED, "Only discontinued products can be reactivated");
		return transitionToActive(product, request.getVariantIds(),
				EnumSet.of(LifecycleState.DRAFT, LifecycleState.DISCONTINUED));
	}

	/** Discontinues the product and every variant that isn't discontinued yet. */
	@Transactional
	public Product discontinue(UUID id, String ifMatch) {
		ProductEntity product = findForUpdate(id);
		ETags.requireMatch(ifMatch, product.getVersion());
		requireState(product, LifecycleState.ACTIVE, "Only active products can be discontinued");
		Instant now = now();
		for (VariantEntity variant : variants.findByProductIdOrderByCreatedAtAscIdAsc(id)) {
			if (variant.getLifecycleState() != LifecycleState.DISCONTINUED) {
				variant.transitionTo(LifecycleState.DISCONTINUED, now);
			}
		}
		product.transitionTo(LifecycleState.DISCONTINUED, now);
		return saved(product);
	}

	/**
	 * Activation checks, all reported together (409 {@code activation-requirements-unmet}): required
	 * product attributes present; each named variant belongs to the product, is in an allowed state and
	 * has its required attributes; and at least one variant ends up active.
	 */
	private Product transitionToActive(ProductEntity product, Collection<UUID> variantIds, Set<LifecycleState> allowedVariantStates) {
		List<FieldError> unmet = new ArrayList<>();
		for (String code : rules.missingRequired(product.getProductTypeCode(), AttributeLevel.PRODUCT, product.getAttributes())) {
			unmet.add(ApiException.fieldError("/attributes/" + code, "required", "Required for activation"));
		}

		Map<UUID, VariantEntity> own = variants.findByProductIdOrderByCreatedAtAscIdAsc(product.getId())
			.stream()
			.collect(Collectors.toMap(VariantEntity::getId, Function.identity()));
		List<VariantEntity> toActivate = new ArrayList<>();
		int index = 0;
		for (UUID variantId : variantIds) {
			String pointer = "/variantIds/" + index++;
			VariantEntity variant = own.get(variantId);
			if (variant == null) {
				unmet.add(ApiException.fieldError(pointer, "unknown-variant", "Not a variant of this product"));
				continue;
			}
			if (!allowedVariantStates.contains(variant.getLifecycleState())) {
				unmet.add(ApiException.fieldError(pointer, "invalid-state", "This variant can't be activated from its current state"));
				continue;
			}
			List<String> missing = rules.missingRequired(product.getProductTypeCode(), AttributeLevel.VARIANT,
					variant.getAttributes());
			if (!missing.isEmpty()) {
				unmet.add(ApiException.fieldError(pointer, "required-attributes-missing",
						"Missing required attributes: " + String.join(", ", missing)));
				continue;
			}
			toActivate.add(variant);
		}
		long alreadyActive = own.values().stream().filter(v -> v.getLifecycleState() == LifecycleState.ACTIVE).count();
		if (alreadyActive + toActivate.size() == 0 && unmet.stream().noneMatch(e -> e.getPointer().startsWith("/variantIds/"))) {
			unmet.add(ApiException.fieldError("/variantIds", "active-variant-required",
					"At least one variant must be active; name draft variants to activate with the product"));
		}
		if (!unmet.isEmpty()) {
			throw new ApiException(ProblemType.ACTIVATION_REQUIREMENTS_UNMET, null, unmet);
		}

		Instant now = now();
		toActivate.forEach(v -> v.transitionTo(LifecycleState.ACTIVE, now));
		product.transitionTo(LifecycleState.ACTIVE, now);
		return saved(product);
	}

	private Product saved(ProductEntity product) {
		ProductEntity saved = products.saveAndFlush(product);
		outbox.changed(saved.getId());
		return ProductMapper.toApi(saved);
	}

	private static void requireState(ProductEntity product, LifecycleState expected, String detail) {
		if (product.getLifecycleState() != expected) {
			throw new ApiException(ProblemType.INVALID_TRANSITION, detail);
		}
	}

	private ProductEntity find(UUID id) {
		return products.findById(id).orElseThrow(() -> ApiException.notFound("Product"));
	}

	private ProductEntity findForUpdate(UUID id) {
		return products.findByIdForUpdate(id).orElseThrow(() -> ApiException.notFound("Product"));
	}

	private Instant now() {
		return clock.instant();
	}

	private static Map<String, Object> attributes(Map<String, Object> requested) {
		return requested == null ? Map.of() : requested;
	}

	private static ProductSearch.After decodeCursor(String cursor) {
		String raw = Cursors.decode(cursor);
		if (raw == null) {
			return null;
		}
		int bar = raw.indexOf('|');
		try {
			if (bar > 0) {
				return new ProductSearch.After(Instant.parse(raw.substring(0, bar)), UUID.fromString(raw.substring(bar + 1)));
			}
		}
		catch (DateTimeParseException | IllegalArgumentException ex) {
			// fall through
		}
		throw ApiException.validation(List.of(ApiException.fieldError("/cursor", "invalid-cursor",
				"Use the nextCursor value from a previous page")));
	}

}
