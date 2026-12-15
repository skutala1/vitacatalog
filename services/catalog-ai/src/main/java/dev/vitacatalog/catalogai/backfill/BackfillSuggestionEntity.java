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

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A value that waits for a person's decision, or got one. */
@Entity
@Table(name = "backfill_suggestion")
class BackfillSuggestionEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "item_id")
	private UUID itemId;

	@Column(name = "attribute_code")
	private String attributeCode;

	private String level;

	/** JSON text. */
	@JdbcTypeCode(SqlTypes.JSON)
	private String value;

	private String quote;

	private SuggestionStatus status = SuggestionStatus.PENDING;

	@Column(name = "decided_at")
	private Instant decidedAt;

	@Version
	private long version;

	@Column(name = "created_at")
	private Instant createdAt;

	protected BackfillSuggestionEntity() {
	}

	BackfillSuggestionEntity(UUID itemId, String attributeCode, String level, String value, String quote, Instant now) {
		this.itemId = itemId;
		this.attributeCode = attributeCode;
		this.level = level;
		this.value = value;
		this.quote = quote;
		this.createdAt = now;
	}

	void decide(SuggestionStatus decision, Instant now) {
		this.status = decision;
		this.decidedAt = now;
	}

	UUID getId() {
		return id;
	}

	UUID getItemId() {
		return itemId;
	}

	String getAttributeCode() {
		return attributeCode;
	}

	String getLevel() {
		return level;
	}

	String getValue() {
		return value;
	}

	String getQuote() {
		return quote;
	}

	SuggestionStatus getStatus() {
		return status;
	}

	Instant getDecidedAt() {
		return decidedAt;
	}

}
