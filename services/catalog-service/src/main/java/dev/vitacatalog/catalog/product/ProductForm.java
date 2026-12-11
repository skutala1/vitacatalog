package dev.vitacatalog.catalog.product;

import dev.vitacatalog.catalog.persistence.DbEnum;

public enum ProductForm implements DbEnum {

	CAPSULE("capsule"), SOFTGEL("softgel"), TABLET("tablet"), GUMMY("gummy"), POWDER("powder"), LIQUID("liquid");

	private final String dbValue;

	ProductForm(String dbValue) {
		this.dbValue = dbValue;
	}

	@Override
	public String dbValue() {
		return dbValue;
	}

	public static ProductForm fromDb(String value) {
		for (ProductForm e : values()) {
			if (e.dbValue.equals(value)) {
				return e;
			}
		}
		throw new IllegalArgumentException("Unknown ProductForm");
	}

	@jakarta.persistence.Converter(autoApply = true)
	static class JpaConverter extends DbEnum.Converter<ProductForm> {

		JpaConverter() {
			super(ProductForm.class);
		}

	}

}
