package dev.vitacatalog.catalogai.backfill;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import dev.vitacatalog.catalogai.backfill.BackfillJobs.RunningJob;
import dev.vitacatalog.catalogai.catalog.AttributeRegistry;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;
import dev.vitacatalog.catalogai.claude.BatchAnswer;
import dev.vitacatalog.catalogai.claude.BatchUnavailableException;
import dev.vitacatalog.catalogai.claude.LabelBatches;
import dev.vitacatalog.catalogai.suggestion.AnswerChecker;

/**
 * Fetches the answers of finished batches and stores the ones that pass the checks (ADR 0012). Every label is saved in
 * its own transaction. If something fails, the next run continues with the labels that have no result yet.
 */
@Component
class BackfillCollector {

	private static final Logger log = LoggerFactory.getLogger(BackfillCollector.class);

	private final BackfillJobs jobs;

	private final BackfillResultStore store;

	private final LabelBatches batches;

	private final AttributeRegistry registry;

	private final AnswerChecker checker;

	BackfillCollector(BackfillJobs jobs, BackfillResultStore store, LabelBatches batches, AttributeRegistry registry,
			AnswerChecker checker) {
		this.jobs = jobs;
		this.store = store;
		this.batches = batches;
		this.registry = registry;
		this.checker = checker;
	}

	@Scheduled(fixedDelayString = "${catalog-ai.backfill.collect-interval}",
			initialDelayString = "${catalog-ai.backfill.collect-interval}")
	void collect() {
		try {
			jobs.findRunning().forEach(this::collect);
		}
		catch (RuntimeException ex) {
			// Only the type: messages of the database can hold values.
			log.error("Looking for finished batches failed, will try again: {}", ex.getClass().getName());
		}
	}

	private void collect(RunningJob job) {
		try {
			Optional<List<BatchAnswer>> answers = batches.answers(job.batchId());
			if (answers.isPresent()) {
				save(job, answers.get());
				return;
			}
		}
		catch (BatchUnavailableException ex) {
			if (ex.isGone()) {
				giveUp(job);
				return;
			}
		}
		catch (RuntimeException ex) {
			log.error("Collecting backfill job {} failed, will try again: {}", job.id(), ex.getClass().getName());
		}
		if (job.overdue()) {
			giveUp(job);
		}
	}

	/** Otherwise the job would block all others forever. */
	private void giveUp(RunningJob job) {
		log.error("The results of backfill job {} can't be collected. Batch: {}", job.id(), job.batchId());
		jobs.failed(job.id(), FailureReason.RESULTS_UNAVAILABLE);
	}

	private void save(RunningJob job, List<BatchAnswer> answers) {
		Map<String, BatchAnswer> answerById = answers.stream()
			.collect(Collectors.toMap(BatchAnswer::labelId, Function.identity(), (first, second) -> first));
		Map<String, List<AttributeDefinition>> attributesByType = new HashMap<>();
		List<BackfillItemEntity> items = store.itemsWithoutResult(job.id());
		for (BackfillItemEntity item : items) {
			BatchAnswer answer = answerById.get(item.getId().toString());
			if (answer == null) {
				store.saveWithoutAnswer(item.getId(), ItemOutcome.ERROR);
			}
			else if (answer.status() != BatchAnswer.Status.READ) {
				store.saveWithoutAnswer(item.getId(), ItemOutcome.valueOf(answer.status().name()));
			}
			else {
				// A type that was deleted meanwhile has no attributes: its answers are rejected as unknown.
				saveRead(item, answer, attributesByType.computeIfAbsent(item.getProductType(),
						type -> registry.settableAttributes(type).orElse(List.of())));
			}
		}
		jobs.completed(job.id());
		log.info("Backfill job {} is completed: saved {} results", job.id(), items.size());
	}

	private void saveRead(BackfillItemEntity item, BatchAnswer answer, List<AttributeDefinition> attributes) {
		AnswerChecker.Checked checked;
		try {
			checked = checker.check(answer.answer().findings(), attributes, item.getLabelText());
		}
		catch (RuntimeException ex) {
			saveUnusable(item, ex);
			return;
		}
		try {
			store.saveRead(item.getId(), answer.answer().model(), checked);
		}
		// PostgreSQL can't store every text that JSON allows, such as NUL. An outage is a different exception: then the
		// answer is still good, and the next run tries again.
		catch (DataIntegrityViolationException | JpaSystemException ex) {
			saveUnusable(item, ex);
		}
	}

	/** One bad answer must not block the rest. If another instance saved this label first, its result stays. */
	private void saveUnusable(BackfillItemEntity item, RuntimeException ex) {
		log.warn("An answer of backfill job item {} can't be used: {}", item.getId(), ex.getClass().getName());
		store.saveWithoutAnswer(item.getId(), ItemOutcome.UNUSABLE_ANSWER);
	}

}
