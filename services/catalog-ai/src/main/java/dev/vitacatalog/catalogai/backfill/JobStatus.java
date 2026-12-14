package dev.vitacatalog.catalogai.backfill;

import jakarta.persistence.Converter;

/** The spec explains the values. */
enum JobStatus {

	SUBMITTING, RUNNING, COMPLETED, FAILED;

	@Converter(autoApply = true)
	static class JpaConverter extends DbEnum<JobStatus> {

		JpaConverter() {
			super(JobStatus.class);
		}

	}

}
