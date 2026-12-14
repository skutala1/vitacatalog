package dev.vitacatalog.catalogai.backfill;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/** One label of a job. Never changes, so there is no version column. */
@Entity
@Immutable
@Table(name = "backfill_item")
class BackfillItemEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "job_id")
	private UUID jobId;

	@Column(name = "product_id")
	private UUID productId;

	@Column(name = "product_type")
	private String productType;

	@Column(name = "label_text")
	private String labelText;

	protected BackfillItemEntity() {
	}

	BackfillItemEntity(UUID jobId, UUID productId, String productType, String labelText) {
		this.jobId = jobId;
		this.productId = productId;
		this.productType = productType;
		this.labelText = labelText;
	}

	UUID getId() {
		return id;
	}

	UUID getProductId() {
		return productId;
	}

	String getProductType() {
		return productType;
	}

	String getLabelText() {
		return labelText;
	}

}
