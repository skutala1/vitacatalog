package dev.vitacatalog.catalog.product;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/**
 * A note that a product changed and has to be published (ADR 0011). Rows are only added and deleted, never updated,
 * so there is no version column.
 */
@Entity
@Immutable
@Table(name = "product_outbox")
class ProductOutboxEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "product_id")
	private UUID productId;

	@Column(name = "created_at")
	private Instant createdAt;

	protected ProductOutboxEntity() {
	}

	ProductOutboxEntity(UUID productId, Instant now) {
		this.productId = productId;
		this.createdAt = now;
	}

	Long getId() {
		return id;
	}

	UUID getProductId() {
		return productId;
	}

}
