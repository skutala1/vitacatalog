package dev.vitacatalog.catalogai.backfill;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Its items refer to it by id; there is no association (ADR 0004). */
@Entity
@Table(name = "backfill_job")
class BackfillJobEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	private JobStatus status = JobStatus.SUBMITTING;

	@Column(name = "failure_reason")
	private FailureReason failureReason;

	@Column(name = "batch_id")
	private String batchId;

	@Column(name = "item_count")
	private int itemCount;

	@Version
	private long version;

	@Column(name = "created_at")
	private Instant createdAt;

	@Column(name = "updated_at")
	private Instant updatedAt;

	protected BackfillJobEntity() {
	}

	BackfillJobEntity(int itemCount, Instant now) {
		this.itemCount = itemCount;
		this.createdAt = now;
		this.updatedAt = now;
	}

	void running(String batchId, Instant now) {
		this.status = JobStatus.RUNNING;
		this.batchId = batchId;
		this.updatedAt = now;
	}

	/** Does nothing if another instance ended the job first. */
	void completed(Instant now) {
		if (status != JobStatus.RUNNING) {
			return;
		}
		this.status = JobStatus.COMPLETED;
		this.updatedAt = now;
	}

	/** Does nothing if another instance ended the job first. */
	void failed(FailureReason reason, Instant now) {
		if (status != JobStatus.SUBMITTING && status != JobStatus.RUNNING) {
			return;
		}
		this.status = JobStatus.FAILED;
		this.failureReason = reason;
		this.updatedAt = now;
	}

	UUID getId() {
		return id;
	}

	JobStatus getStatus() {
		return status;
	}

	FailureReason getFailureReason() {
		return failureReason;
	}

	String getBatchId() {
		return batchId;
	}

	int getItemCount() {
		return itemCount;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	Instant getUpdatedAt() {
		return updatedAt;
	}

}
