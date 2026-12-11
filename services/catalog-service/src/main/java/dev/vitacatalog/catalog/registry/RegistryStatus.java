package dev.vitacatalog.catalog.registry;

import dev.vitacatalog.catalog.persistence.DbEnum;

public enum RegistryStatus implements DbEnum {

	ACTIVE("active"), DEPRECATED("deprecated");

	private final String dbValue;

	RegistryStatus(String dbValue) {
		this.dbValue = dbValue;
	}

	@Override
	public String dbValue() {
		return dbValue;
	}

	@jakarta.persistence.Converter(autoApply = true)
	static class JpaConverter extends DbEnum.Converter<RegistryStatus> {

		JpaConverter() {
			super(RegistryStatus.class);
		}

	}

}
