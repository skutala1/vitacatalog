package dev.vitacatalog.catalog.product;

import dev.vitacatalog.catalog.persistence.DbEnum;

public enum PackUnit implements DbEnum {

	COUNT("count"), G("g"), ML("ml");

	private final String dbValue;

	PackUnit(String dbValue) {
		this.dbValue = dbValue;
	}

	@Override
	public String dbValue() {
		return dbValue;
	}

	public static PackUnit fromDb(String value) {
		for (PackUnit e : values()) {
			if (e.dbValue.equals(value)) {
				return e;
			}
		}
		throw new IllegalArgumentException("Unknown PackUnit");
	}

	@jakarta.persistence.Converter(autoApply = true)
	static class JpaConverter extends DbEnum.Converter<PackUnit> {

		JpaConverter() {
			super(PackUnit.class);
		}

	}

}
