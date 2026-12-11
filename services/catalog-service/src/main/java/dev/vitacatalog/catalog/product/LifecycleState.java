package dev.vitacatalog.catalog.product;

import dev.vitacatalog.catalog.persistence.DbEnum;

public enum LifecycleState implements DbEnum {

	DRAFT("draft"), ACTIVE("active"), DISCONTINUED("discontinued");

	private final String dbValue;

	LifecycleState(String dbValue) {
		this.dbValue = dbValue;
	}

	@Override
	public String dbValue() {
		return dbValue;
	}

	public static LifecycleState fromDb(String value) {
		for (LifecycleState e : values()) {
			if (e.dbValue.equals(value)) {
				return e;
			}
		}
		throw new IllegalArgumentException("Unknown LifecycleState");
	}

	@jakarta.persistence.Converter(autoApply = true)
	static class JpaConverter extends DbEnum.Converter<LifecycleState> {

		JpaConverter() {
			super(LifecycleState.class);
		}

	}

}
