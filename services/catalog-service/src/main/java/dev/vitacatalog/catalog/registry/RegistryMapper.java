package dev.vitacatalog.catalog.registry;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import dev.vitacatalog.catalog.api.model.AttributeConstraints;
import dev.vitacatalog.catalog.api.model.AttributeDefinition;
import dev.vitacatalog.catalog.api.model.ProductType;
import dev.vitacatalog.catalog.api.model.ProductTypeAttribute;

/** Maps registry entities to the generated API models (and back for enums and constraints). */
final class RegistryMapper {

	private RegistryMapper() {
	}

	static AttributeDefinition toApi(AttributeDefinitionEntity e) {
		return new AttributeDefinition()
			.code(e.getCode())
			.dataType(dev.vitacatalog.catalog.api.model.AttributeDataType.fromValue(e.getDataType().dbValue()))
			.level(toApi(e.getLevel()))
			.unit(e.getUnit())
			.label(e.getLabel())
			.allowedValues(e.getAllowedValues() == null ? null : new LinkedHashSet<>(e.getAllowedValues()))
			.constraints(toApi(e.getConstraints()))
			.filterable(e.isFilterable())
			.searchable(e.isSearchable())
			.status(toApi(e.getStatus()))
			.version(e.getVersion())
			.createdAt(utc(e.getCreatedAt()))
			.updatedAt(utc(e.getUpdatedAt()));
	}

	/** {@code levels} maps attribute code to the level read from its definition. */
	static ProductType toApi(ProductTypeEntity e, Map<String, AttributeLevel> levels) {
		List<ProductTypeAttribute> attributes = e.getAttributes()
			.stream()
			.sorted(Comparator.comparing(ProductTypeAttributeValue::attributeCode))
			.map(a -> new ProductTypeAttribute(a.attributeCode(), a.required()).level(toApi(levels.get(a.attributeCode()))))
			.toList();
		return new ProductType()
			.code(e.getCode())
			.name(e.getName())
			.attributes(attributes)
			.status(toApi(e.getStatus()))
			.version(e.getVersion())
			.createdAt(utc(e.getCreatedAt()))
			.updatedAt(utc(e.getUpdatedAt()));
	}

	static AttributeConstraintsValue fromApi(AttributeConstraints c) {
		if (c == null) {
			return null;
		}
		var value = new AttributeConstraintsValue(c.getMin(), c.getMax(), c.getMaxLength(), c.getPattern());
		return value.noLimits() ? null : value;
	}

	static AttributeDataType fromApi(dev.vitacatalog.catalog.api.model.AttributeDataType t) {
		return AttributeDataType.valueOf(t.name());
	}

	static AttributeLevel fromApi(dev.vitacatalog.catalog.api.model.AttributeLevel l) {
		return l == null ? null : AttributeLevel.valueOf(l.name());
	}

	static RegistryStatus fromApi(dev.vitacatalog.catalog.api.model.RegistryStatus s) {
		return s == null ? null : RegistryStatus.valueOf(s.name());
	}

	private static AttributeConstraints toApi(AttributeConstraintsValue c) {
		if (c == null) {
			return null;
		}
		return new AttributeConstraints().min(c.min()).max(c.max()).maxLength(c.maxLength()).pattern(c.pattern());
	}

	private static dev.vitacatalog.catalog.api.model.AttributeLevel toApi(AttributeLevel level) {
		return level == null ? null : dev.vitacatalog.catalog.api.model.AttributeLevel.fromValue(level.dbValue());
	}

	private static dev.vitacatalog.catalog.api.model.RegistryStatus toApi(RegistryStatus status) {
		return dev.vitacatalog.catalog.api.model.RegistryStatus.fromValue(status.dbValue());
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

}
