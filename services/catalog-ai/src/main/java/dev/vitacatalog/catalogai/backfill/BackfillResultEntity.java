package dev.vitacatalog.catalogai.backfill;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** What became of one label. Never changes, so there is no version column. */
@Entity
@Immutable
@Table(name = "backfill_result")
class BackfillResultEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "item_id")
	private UUID itemId;

	private ItemOutcome outcome;

	private String model;

	@JdbcTypeCode(SqlTypes.JSON)
	private List<RejectedAnswer> rejected;

	@Column(name = "created_at")
	private Instant createdAt;

	protected BackfillResultEntity() {
	}

	BackfillResultEntity(UUID itemId, ItemOutcome outcome, String model, List<RejectedAnswer> rejected, Instant now) {
		this.itemId = itemId;
		this.outcome = outcome;
		this.model = model;
		this.rejected = rejected;
		this.createdAt = now;
	}

	UUID getItemId() {
		return itemId;
	}

	ItemOutcome getOutcome() {
		return outcome;
	}

	String getModel() {
		return model;
	}

	List<RejectedAnswer> getRejected() {
		return rejected;
	}

}
