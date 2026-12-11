package dev.vitacatalog.catalog.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import dev.vitacatalog.catalog.api.model.FieldError;
import dev.vitacatalog.catalog.web.ApiException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registry validation of the {@code attributes} of products and variants
 * (docs/catalog-domain-model.md, "Validation rules"). Used by the product services; it never
 * changes the registry.
 */
@Component
public class ProductAttributeRules {

	private final ProductTypeRepository productTypes;

	private final AttributeDefinitionRepository definitions;

	private final AttributeValueValidator valueValidator;

	private final JsonMapper jsonMapper;

	ProductAttributeRules(ProductTypeRepository productTypes, AttributeDefinitionRepository definitions,
			AttributeValueValidator valueValidator, JsonMapper jsonMapper) {
		this.productTypes = productTypes;
		this.definitions = definitions;
		this.valueValidator = valueValidator;
		this.jsonMapper = jsonMapper;
	}

	/** The type's status, or empty if no such type exists. */
	@Transactional(readOnly = true)
	public Optional<RegistryStatus> productTypeStatus(String productTypeCode) {
		return productTypes.findById(productTypeCode).map(ProductTypeEntity::getStatus);
	}

	/**
	 * Rules 1, 2 and 4: every key is a registered attribute allowed for the type at this level, every
	 * value matches its definition, and deprecated attributes keep their existing value but can't be newly
	 * set or changed. One error per offending key, pointing at {@code /attributes/<code>}.
	 */
	@Transactional(readOnly = true)
	public List<FieldError> check(String productTypeCode, AttributeLevel level, Map<String, Object> attributes,
			Map<String, Object> previous) {
		Set<String> allowedForType = allowedCodes(productTypeCode);
		Map<String, AttributeDefinitionEntity> known = definitions.findAllById(attributes.keySet())
			.stream()
			.collect(Collectors.toMap(AttributeDefinitionEntity::getCode, d -> d));

		List<FieldError> errors = new ArrayList<>();
		for (String code : new TreeSet<>(attributes.keySet())) {
			Object value = attributes.get(code);
			String pointer = "/attributes/" + code;
			AttributeDefinitionEntity definition = known.get(code);
			if (definition == null) {
				errors.add(ApiException.fieldError(pointer, "unknown-attribute", "Not a registered attribute"));
			}
			else if (definition.getLevel() != level) {
				errors.add(ApiException.fieldError(pointer, "wrong-level",
						"This attribute belongs on the " + definition.getLevel().dbValue() + " level"));
			}
			else if (!allowedForType.contains(code)) {
				errors.add(ApiException.fieldError(pointer, "not-allowed-for-type", "The product type doesn't list this attribute"));
			}
			else if (!definition.isActive() && !Objects.equals(value, previous.get(code))) {
				errors.add(ApiException.fieldError(pointer, "attribute-deprecated",
						"Deprecated attributes keep their value but can't be newly set"));
			}
			else if (value == null) {
				errors.add(ApiException.fieldError(pointer, "type-mismatch", "Null is not a valid value; leave the key out"));
			}
			else {
				valueValidator
					.check(jsonMapper.valueToTree(value), definition.getDataType(), definition.getAllowedValues(),
							definition.getConstraints())
					.ifPresent(reason -> errors.add(ApiException.fieldError(pointer, reason, message(reason))));
			}
		}
		return errors;
	}

	/** Rule 3: required attributes of the type at this level that {@code attributes} lacks, sorted. */
	@Transactional(readOnly = true)
	public List<String> missingRequired(String productTypeCode, AttributeLevel level, Map<String, Object> attributes) {
		return requiredCodes(productTypeCode, level).stream().filter(code -> !attributes.containsKey(code)).toList();
	}

	/** Required attributes of the type at this level, sorted. */
	@Transactional(readOnly = true)
	public List<String> requiredCodes(String productTypeCode, AttributeLevel level) {
		Set<String> required = productTypes.findById(productTypeCode)
			.map(t -> t.getAttributes()
				.stream()
				.filter(ProductTypeAttributeValue::required)
				.map(ProductTypeAttributeValue::attributeCode)
				.collect(Collectors.toSet()))
			.orElse(Set.of());
		return definitions.findAllById(required)
			.stream()
			.filter(d -> d.getLevel() == level)
			.map(AttributeDefinitionEntity::getCode)
			.sorted()
			.toList();
	}

	private Set<String> allowedCodes(String productTypeCode) {
		return productTypes.findById(productTypeCode)
			.map(t -> t.getAttributes().stream().map(ProductTypeAttributeValue::attributeCode).collect(Collectors.toSet()))
			.orElse(Set.of());
	}

	private static String message(String reason) {
		return switch (reason) {
			case AttributeValueValidator.TYPE_MISMATCH -> "The value doesn't match the attribute's data type";
			case AttributeValueValidator.NOT_ALLOWED_VALUE -> "The value is not one of the allowed values";
			case AttributeValueValidator.OUT_OF_RANGE -> "The value is outside the allowed range";
			case AttributeValueValidator.TOO_LONG -> "The value is too long";
			case AttributeValueValidator.PATTERN_MISMATCH -> "The value doesn't match the required pattern";
			case AttributeValueValidator.PATTERN_TIMEOUT -> "The value couldn't be checked against the pattern in time";
			default -> "The value is not valid";
		};
	}

}
