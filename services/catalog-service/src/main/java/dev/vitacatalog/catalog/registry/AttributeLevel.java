package dev.vitacatalog.catalog.registry;

import dev.vitacatalog.catalog.persistence.DbEnum;

public enum AttributeLevel implements DbEnum {

	PRODUCT("product"), VARIANT("variant");

	private final String dbValue;

	AttributeLevel(String dbValue) {
		this.dbValue = dbValue;
	}

	@Override
	public String dbValue() {
		return dbValue;
	}

	@jakarta.persistence.Converter(autoApply = true)
	static class JpaConverter extends DbEnum.Converter<AttributeLevel> {

		JpaConverter() {
			super(AttributeLevel.class);
		}

	}

}
