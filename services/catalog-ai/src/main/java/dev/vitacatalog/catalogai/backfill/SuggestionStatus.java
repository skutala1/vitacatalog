package dev.vitacatalog.catalogai.backfill;

import jakarta.persistence.Converter;

/** The spec explains the values. */
enum SuggestionStatus {

	PENDING, ACCEPTED, REJECTED;

	@Converter(autoApply = true)
	static class JpaConverter extends DbEnum<SuggestionStatus> {

		JpaConverter() {
			super(SuggestionStatus.class);
		}

	}

}
