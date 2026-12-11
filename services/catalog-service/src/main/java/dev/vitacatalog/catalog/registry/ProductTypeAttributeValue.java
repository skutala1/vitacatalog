package dev.vitacatalog.catalog.registry;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** One row of {@code product_type_attribute}: an allowed attribute and whether activation requires it. */
@Embeddable
public record ProductTypeAttributeValue(
		@Column(name = "attribute_code") String attributeCode,
		@Column(name = "required") boolean required) {
}
