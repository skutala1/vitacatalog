package dev.vitacatalog.catalog.registry;

import dev.vitacatalog.catalog.persistence.DbEnum;

public enum AttributeDataType implements DbEnum {

	STRING("string"), INTEGER("integer"), DECIMAL("decimal"), BOOLEAN("boolean"), ENUM("enum"), STRING_LIST("string_list");

	private final String dbValue;

	AttributeDataType(String dbValue) {
		this.dbValue = dbValue;
	}

	@Override
	public String dbValue() {
		return dbValue;
	}

	public boolean isNumeric() {
		return this == INTEGER || this == DECIMAL;
	}

	/** Types whose values (or list items) are free text, so maxLength and pattern apply. */
	public boolean isText() {
		return this == STRING || this == STRING_LIST;
	}

	@jakarta.persistence.Converter(autoApply = true)
	static class JpaConverter extends DbEnum.Converter<AttributeDataType> {

		JpaConverter() {
			super(AttributeDataType.class);
		}

	}

}
