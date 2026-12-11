package dev.vitacatalog.catalog.product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/** A sellable SKU. Refers to its product by id only (ADR 0004: no cross-aggregate association). */
@Entity
@Table(name = "variant")
public class VariantEntity {

	@Id
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	private UUID id;

	@Column(name = "product_id", updatable = false)
	private UUID productId;

	private String sku;

	@Column(name = "pack_quantity")
	private BigDecimal packQuantity;

	@Column(name = "pack_unit")
	private PackUnit packUnit;

	@Column(name = "servings_per_container")
	private Integer servingsPerContainer;

	@Column(name = "lifecycle_state")
	private LifecycleState lifecycleState;

	@JdbcTypeCode(SqlTypes.JSON)
	private Map<String, Object> attributes = new LinkedHashMap<>();

	@Version
	private Long version;

	@Column(name = "created_at", updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at")
	private Instant updatedAt;

	protected VariantEntity() {
	}

	public VariantEntity(UUID productId, Instant now) {
		this.productId = productId;
		this.lifecycleState = LifecycleState.DRAFT;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void edit(String sku, BigDecimal packQuantity, PackUnit packUnit, Integer servingsPerContainer,
			Map<String, Object> attributes, Instant now) {
		this.sku = sku;
		this.packQuantity = packQuantity;
		this.packUnit = packUnit;
		this.servingsPerContainer = servingsPerContainer;
		this.attributes = new LinkedHashMap<>(attributes);
		this.updatedAt = now;
	}

	public void transitionTo(LifecycleState state, Instant now) {
		this.lifecycleState = state;
		this.updatedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public UUID getProductId() {
		return productId;
	}

	public String getSku() {
		return sku;
	}

	public BigDecimal getPackQuantity() {
		return packQuantity;
	}

	public PackUnit getPackUnit() {
		return packUnit;
	}

	public Integer getServingsPerContainer() {
		return servingsPerContainer;
	}

	public LifecycleState getLifecycleState() {
		return lifecycleState;
	}

	public Map<String, Object> getAttributes() {
		return Map.copyOf(attributes);
	}

	public Long getVersion() {
		return version;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
