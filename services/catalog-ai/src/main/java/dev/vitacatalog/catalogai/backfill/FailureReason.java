package dev.vitacatalog.catalogai.backfill;

import jakarta.persistence.Converter;

/** The spec explains the values. */
enum FailureReason {

	SUBMISSION_REFUSED, SUBMISSION_UNCLEAR, RESULTS_UNAVAILABLE;

	@Converter(autoApply = true)
	static class JpaConverter extends DbEnum<FailureReason> {

		JpaConverter() {
			super(FailureReason.class);
		}

	}

}
