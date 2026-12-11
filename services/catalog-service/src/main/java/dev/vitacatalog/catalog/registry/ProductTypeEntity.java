package dev.vitacatalog.catalog.registry;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.BatchSize;

/**
 * A product type and its allowed attributes. The attribute rows are an element collection owned by
 * the type (ADR 0004: the one owned collection), so changing them bumps the type's version.
 */
@Entity
@Table(name = "product_type")
public class ProductTypeEntity {

	@Id
	private String code;

	private String name;

	private RegistryStatus status;

	@ElementCollection
	@CollectionTable(name = "product_type_attribute", joinColumns = @JoinColumn(name = "product_type_code"))
	@BatchSize(size = 50)
	private Set<ProductTypeAttributeValue> attributes = new HashSet<>();

	@Version
	private Long version;

	@Column(name = "created_at", updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at")
	private Instant updatedAt;

	protected ProductTypeEntity() {
	}

	public ProductTypeEntity(String code, Instant now) {
		this.code = code;
		this.status = RegistryStatus.ACTIVE;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void edit(String name, Collection<ProductTypeAttributeValue> attributes, Instant now) {
		this.name = name;
		this.attributes.clear();
		this.attributes.addAll(attributes);
		this.updatedAt = now;
	}

	/** Returns false if already deprecated (deprecation is permanent and idempotent). */
	public boolean deprecate(Instant now) {
		if (status == RegistryStatus.DEPRECATED) {
			return false;
		}
		status = RegistryStatus.DEPRECATED;
		updatedAt = now;
		return true;
	}

	public String getCode() {
		return code;
	}

	public String getName() {
		return name;
	}

	public RegistryStatus getStatus() {
		return status;
	}

	public boolean isActive() {
		return status == RegistryStatus.ACTIVE;
	}

	public Set<ProductTypeAttributeValue> getAttributes() {
		return Set.copyOf(attributes);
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
