package dev.vitacatalog.catalog.product;

import dev.vitacatalog.catalog.persistence.DbEnum;

public enum DietaryTag implements DbEnum {

	VEGAN("vegan"), VEGETARIAN("vegetarian"), GLUTEN_FREE("gluten_free"), DAIRY_FREE("dairy_free"), SOY_FREE("soy_free");

	private final String dbValue;

	DietaryTag(String dbValue) {
		this.dbValue = dbValue;
	}

	@Override
	public String dbValue() {
		return dbValue;
	}

	public static DietaryTag fromDb(String value) {
		for (DietaryTag e : values()) {
			if (e.dbValue.equals(value)) {
				return e;
			}
		}
		throw new IllegalArgumentException("Unknown DietaryTag");
	}

	@jakarta.persistence.Converter(autoApply = true)
	static class JpaConverter extends DbEnum.Converter<DietaryTag> {

		JpaConverter() {
			super(DietaryTag.class);
		}

	}

}
