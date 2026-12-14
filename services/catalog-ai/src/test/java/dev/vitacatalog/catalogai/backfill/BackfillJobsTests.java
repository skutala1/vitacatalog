package dev.vitacatalog.catalogai.backfill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;

import dev.vitacatalog.catalogai.ApiTestSupport;
import dev.vitacatalog.catalogai.api.model.BackfillItem;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** What only the database can catch. */
@ExtendWith(OutputCaptureExtension.class)
class BackfillJobsTests extends ApiTestSupport {

	@Autowired
	private BackfillJobs jobs;

	/** Two requests can both pass the early check. The index then refuses the second. */
	@Test
	void theDatabaseAllowsOnlyOneOpenJob() {
		jobs.open(List.of(item(UUID.randomUUID())));

		assertThatThrownBy(() -> jobs.open(List.of(item(UUID.randomUUID()))))
			.isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.type()).isEqualTo(ProblemType.BACKFILL_JOB_OPEN));
	}

	/** PostgreSQL's error details quote the row. The driver is told to leave them out. */
	@Test
	void databaseErrorsDoNotQuoteTheRow(CapturedOutput output) {
		UUID product = UUID.randomUUID();

		assertThatThrownBy(() -> jobs.open(List.of(item(product), item(product))))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("backfill_item_once_per_job")
			.hasMessageNotContaining(product.toString());
		assertThat(output).contains("backfill_item_once_per_job").doesNotContain(product.toString());
		assertThat(db.queryForObject("SELECT count(*) FROM backfill_job", Integer.class)).as("rolled back").isZero();
	}

	private static BackfillItem item(UUID product) {
		return new BackfillItem(product, "vitamin", "Synthetic label");
	}

}
