package dev.vitacatalog.catalog.registry;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.vitacatalog.catalog.api.model.FieldError;
import dev.vitacatalog.catalog.api.model.ProductType;
import dev.vitacatalog.catalog.api.model.ProductTypeAttribute;
import dev.vitacatalog.catalog.api.model.ProductTypeCreate;
import dev.vitacatalog.catalog.api.model.ProductTypeList;
import dev.vitacatalog.catalog.api.model.ProductTypeUpdate;
import dev.vitacatalog.catalog.web.ApiException;
import dev.vitacatalog.catalog.web.ETags;
import dev.vitacatalog.catalog.web.ProblemType;

/** Product types and their attribute lists: rules from docs/catalog-domain-model.md, "Product types". */
@Service
public class ProductTypeService {

	private final ProductTypeRepository repository;

	private final AttributeDefinitionService definitions;

	private final AttributeUsage usage;

	private final Clock clock;

	ProductTypeService(ProductTypeRepository repository, AttributeDefinitionService definitions, AttributeUsage usage,
			Clock clock) {
		this.repository = repository;
		this.definitions = definitions;
		this.usage = usage;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public ProductTypeList list(dev.vitacatalog.catalog.api.model.RegistryStatus status) {
		List<ProductTypeEntity> types = repository.findAllSorted(RegistryMapper.fromApi(status));
		Set<String> codes = types.stream()
			.flatMap(t -> t.getAttributes().stream())
			.map(ProductTypeAttributeValue::attributeCode)
			.collect(Collectors.toSet());
		Map<String, AttributeLevel> levels = levels(definitions.findAll(codes));
		return new ProductTypeList(types.stream().map(t -> RegistryMapper.toApi(t, levels)).toList());
	}

	@Transactional(readOnly = true)
	public ProductType get(String code) {
		return toApi(find(code));
	}

	@Transactional
	public ProductType create(ProductTypeCreate request) {
		if (repository.existsById(request.getCode())) {
			throw new ApiException(ProblemType.CODE_TAKEN, "A product type with this code exists");
		}
		List<ProductTypeAttributeValue> attributes = checkAttributeList(request.getAttributes(), Set.of());
		var entity = new ProductTypeEntity(request.getCode(), clock.instant());
		entity.edit(request.getName(), attributes, clock.instant());
		return toApi(repository.saveAndFlush(entity));
	}

	@Transactional
	public ProductType update(String code, String ifMatch, ProductTypeUpdate request) {
		ProductTypeEntity entity = find(code);
		ETags.requireMatch(ifMatch, entity.getVersion());

		Set<String> current = codes(entity.getAttributes());
		List<ProductTypeAttributeValue> attributes = checkAttributeList(request.getAttributes(), current);

		Set<String> removed = new LinkedHashSet<>(current);
		removed.removeAll(codes(attributes));
		List<FieldError> inUse = removed.stream()
			.sorted()
			.filter(attribute -> usage.typeHasStoredValues(code, attribute))
			.map(attribute -> ApiException.fieldError("/attributes", "attribute-in-use",
					"Attribute " + attribute + " has stored values on products or variants of this type"))
			.toList();
		if (!inUse.isEmpty()) {
			throw new ApiException(ProblemType.ATTRIBUTE_IN_USE, null, inUse);
		}

		entity.edit(request.getName(), attributes, clock.instant());
		return toApi(repository.saveAndFlush(entity));
	}

	@Transactional
	public ProductType deprecate(String code, String ifMatch) {
		ProductTypeEntity entity = find(code);
		ETags.requireMatch(ifMatch, entity.getVersion());
		entity.deprecate(clock.instant());
		return toApi(repository.saveAndFlush(entity));
	}

	@Transactional
	public void delete(String code, String ifMatch) {
		ProductTypeEntity entity = find(code);
		ETags.requireMatch(ifMatch, entity.getVersion());
		if (usage.productTypeHasProducts(code)) {
			throw new ApiException(ProblemType.IN_USE, "Products use this type; deprecate it instead");
		}
		repository.delete(entity);
	}

	/**
	 * Each code once, each a registered attribute (400), and each newly added one active (409).
	 * Attributes the type already lists may stay even if deprecated since.
	 */
	private List<ProductTypeAttributeValue> checkAttributeList(List<ProductTypeAttribute> requested, Set<String> current) {
		Map<String, AttributeDefinitionEntity> known = definitions
			.findAll(requested.stream().map(ProductTypeAttribute::getAttributeCode).collect(Collectors.toSet()));

		List<FieldError> invalid = new ArrayList<>();
		List<FieldError> deprecated = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		List<ProductTypeAttributeValue> result = new ArrayList<>();
		for (int i = 0; i < requested.size(); i++) {
			String attributeCode = requested.get(i).getAttributeCode();
			String pointer = "/attributes/" + i + "/attributeCode";
			AttributeDefinitionEntity definition = known.get(attributeCode);
			if (!seen.add(attributeCode)) {
				invalid.add(ApiException.fieldError(pointer, "duplicate", "Each attribute may appear once"));
			}
			else if (definition == null) {
				invalid.add(ApiException.fieldError(pointer, "unknown-attribute", "No attribute definition with this code"));
			}
			else if (!definition.isActive() && !current.contains(attributeCode)) {
				deprecated.add(ApiException.fieldError(pointer, "attribute-deprecated", "Deprecated attributes can't be added"));
			}
			else {
				result.add(new ProductTypeAttributeValue(attributeCode, requested.get(i).getRequired()));
			}
		}
		if (!invalid.isEmpty()) {
			throw ApiException.validation(invalid);
		}
		if (!deprecated.isEmpty()) {
			throw new ApiException(ProblemType.ATTRIBUTE_DEPRECATED, null, deprecated);
		}
		return result;
	}

	private ProductTypeEntity find(String code) {
		return repository.findById(code).orElseThrow(() -> ApiException.notFound("Product type"));
	}

	private ProductType toApi(ProductTypeEntity entity) {
		return RegistryMapper.toApi(entity, levels(definitions.findAll(codes(entity.getAttributes()))));
	}

	private static Set<String> codes(Iterable<ProductTypeAttributeValue> attributes) {
		Set<String> codes = new HashSet<>();
		attributes.forEach(a -> codes.add(a.attributeCode()));
		return codes;
	}

	private static Map<String, AttributeLevel> levels(Map<String, AttributeDefinitionEntity> byCode) {
		Map<String, AttributeLevel> levels = new HashMap<>();
		byCode.forEach((code, definition) -> levels.put(code, definition.getLevel()));
		return levels;
	}

}
