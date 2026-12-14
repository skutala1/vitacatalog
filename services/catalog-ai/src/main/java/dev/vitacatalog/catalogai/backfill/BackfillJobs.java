package dev.vitacatalog.catalogai.backfill;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.vitacatalog.catalogai.api.model.BackfillItem;
import dev.vitacatalog.catalogai.api.model.BackfillJob;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** The stored state of jobs. Each step is its own short transaction, so none is open while Claude is called. */
@Service
class BackfillJobs {

	private static final Logger log = LoggerFactory.getLogger(BackfillJobs.class);

	private static final Set<JobStatus> OPEN = Set.of(JobStatus.SUBMITTING, JobStatus.RUNNING);

	private static final String ONE_OPEN_JOB = "backfill_job_one_open";

	/** Longer than a submission can take, including the Claude client's timeout. */
	static final Duration SUBMISSION_LIMIT = Duration.ofMinutes(10);

	/** Unfinished requests of a batch expire after 24 hours, and results can be read for 29 days. */
	static final Duration COLLECTION_LIMIT = Duration.ofDays(7);

	record RunningJob(UUID id, String batchId, boolean overdue) {
	}

	record NewJob(UUID id, List<BackfillItemEntity> items) {
	}

	private final BackfillJobRepository jobs;

	private final BackfillItemRepository items;

	private final Clock clock;

	BackfillJobs(BackfillJobRepository jobs, BackfillItemRepository items, Clock clock) {
		this.jobs = jobs;
		this.items = items;
		this.clock = clock;
	}

	/** A service that stopped while submitting leaves its job behind, which would block all others. */
	@Transactional
	public void closeInterrupted() {
		Instant now = clock.instant();
		for (BackfillJobEntity job : jobs.findByStatusAndUpdatedAtBefore(JobStatus.SUBMITTING, now.minus(SUBMISSION_LIMIT))) {
			log.warn("Backfill job {} was interrupted. Its batch may exist", job.getId());
			job.failed(FailureReason.SUBMISSION_UNCLEAR, now);
		}
	}

	/** Refuses early, before anything else is called. {@link #open} has the last word. */
	@Transactional(readOnly = true)
	public void requireNoneOpen() {
		if (jobs.existsByStatusIn(OPEN)) {
			throw anotherIsOpen();
		}
	}

	@Transactional
	public NewJob open(List<BackfillItem> requested) {
		UUID id;
		try {
			id = jobs.saveAndFlush(new BackfillJobEntity(requested.size(), clock.instant())).getId();
		}
		catch (DataIntegrityViolationException ex) {
			if (ex.getCause() instanceof ConstraintViolationException violation
					&& ONE_OPEN_JOB.equals(violation.getConstraintName())) {
				throw anotherIsOpen();
			}
			throw ex;
		}
		return new NewJob(id, items.saveAll(requested.stream()
			.map(item -> new BackfillItemEntity(id, item.getProductId(), item.getProductType(), item.getLabelText()))
			.toList()));
	}

	@Transactional
	public BackfillJob running(UUID id, String batchId) {
		BackfillJobEntity job = jobs.findById(id).orElseThrow();
		job.running(batchId, clock.instant());
		return toApi(job);
	}

	@Transactional(readOnly = true)
	public List<RunningJob> findRunning() {
		Instant limit = clock.instant().minus(COLLECTION_LIMIT);
		return jobs.findByStatus(JobStatus.RUNNING)
			.stream()
			.map(job -> new RunningJob(job.getId(), job.getBatchId(), job.getUpdatedAt().isBefore(limit)))
			.toList();
	}

	@Transactional
	public void completed(UUID id) {
		jobs.findById(id).orElseThrow().completed(clock.instant());
	}

	@Transactional
	public void failed(UUID id, FailureReason reason) {
		jobs.findById(id).orElseThrow().failed(reason, clock.instant());
	}

	@Transactional(readOnly = true)
	public BackfillJob get(UUID id) {
		return toApi(jobs.findById(id).orElseThrow(() -> new ApiException(ProblemType.NOT_FOUND, null)));
	}

	private static BackfillJob toApi(BackfillJobEntity job) {
		BackfillJob result = new BackfillJob(job.getId(), BackfillJob.StatusEnum.fromValue(DbEnum.text(job.getStatus())),
				job.getItemCount(), job.getCreatedAt().atOffset(ZoneOffset.UTC), job.getUpdatedAt().atOffset(ZoneOffset.UTC));
		if (job.getFailureReason() != null) {
			result.setFailureReason(BackfillJob.FailureReasonEnum.fromValue(DbEnum.text(job.getFailureReason())));
		}
		return result;
	}

	private static ApiException anotherIsOpen() {
		return new ApiException(ProblemType.BACKFILL_JOB_OPEN, null);
	}

}
