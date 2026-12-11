package dev.vitacatalog.catalog.product;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import dev.vitacatalog.catalog.api.model.FieldError;
import dev.vitacatalog.catalog.registry.AttributeLevel;
import dev.vitacatalog.catalog.registry.ProductAttributeRules;
import dev.vitacatalog.catalog.registry.RegistryStatus;
import dev.vitacatalog.catalog.web.ApiException;
import dev.vitacatalog.catalog.web.ProblemType;

/** Rules shared by products and variants: product type use and attribute validation per lifecycle state. */
@Component
class CatalogRules {

	private final ProductAttributeRules attributeRules;

	CatalogRules(ProductAttributeRules attributeRules) {
		this.attributeRules = attributeRules;
	}

	/** A product can be given a type only if it exists (400) and isn't deprecated (409). */
	void requireUsableProductType(String productTypeCode) {
		RegistryStatus status = attributeRules.productTypeStatus(productTypeCode)
			.orElseThrow(() -> ApiException.validation(List.of(
					ApiException.fieldError("/productType", "unknown-product-type", "No product type with this code"))));
		if (status == RegistryStatus.DEPRECATED) {
			throw new ApiException(ProblemType.PRODUCT_TYPE_DEPRECATED, "Choose an active product type");
		}
	}

	/**
	 * Validates attributes for a write (400 on failure). A draft may lack required attributes. An active
	 * or discontinued resource may not drop a required attribute it has. Required attributes it never
	 * had are only demanded at its next activation (domain model, "Product types").
	 */
	void checkAttributes(String productTypeCode, AttributeLevel level, LifecycleState state, Map<String, Object> next,
			Map<String, Object> previous) {
		List<FieldError> errors = new ArrayList<>(attributeRules.check(productTypeCode, level, next, previous));
		if (state != LifecycleState.DRAFT) {
			for (String code : attributeRules.requiredCodes(productTypeCode, level)) {
				if (previous.containsKey(code) && !next.containsKey(code)) {
					errors.add(ApiException.fieldError("/attributes/" + code, "required",
							"Required attributes can't be removed once activated"));
				}
			}
		}
		if (!errors.isEmpty()) {
			throw ApiException.validation(errors);
		}
	}

	List<String> missingRequired(String productTypeCode, AttributeLevel level, Map<String, Object> attributes) {
		return attributeRules.missingRequired(productTypeCode, level, attributes);
	}

}
