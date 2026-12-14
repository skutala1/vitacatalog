package dev.vitacatalog.catalogai.backfill;

import jakarta.persistence.Converter;

/** The spec explains the values. */
enum ItemOutcome {

	READ, DECLINED, UNUSABLE_ANSWER, ERROR, EXPIRED, CANCELED;

	@Converter(autoApply = true)
	static class JpaConverter extends DbEnum<ItemOutcome> {

		JpaConverter() {
			super(ItemOutcome.class);
		}

	}

}
