package dev.vitacatalog.catalog.registry;

import java.time.Instant;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A registry entry. {@code code}, {@code dataType}, {@code level} and {@code unit} never change. */
@Entity
@Table(name = "attribute_definition")
public class AttributeDefinitionEntity {

	@Id
	private String code;

	private String label;

	@Column(name = "data_type", updatable = false)
	private AttributeDataType dataType;

	@Column(updatable = false)
	private String unit;

	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "allowed_values")
	private List<String> allowedValues;

	@JdbcTypeCode(SqlTypes.JSON)
	private AttributeConstraintsValue constraints;

	@Column(updatable = false)
	private AttributeLevel level;

	private boolean filterable;

	private boolean searchable;

	private RegistryStatus status;

	@Version
	private Long version;

	@Column(name = "created_at", updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at")
	private Instant updatedAt;

	protected AttributeDefinitionEntity() {
	}

	public AttributeDefinitionEntity(String code, AttributeDataType dataType, AttributeLevel level, String unit, Instant now) {
		this.code = code;
		this.dataType = dataType;
		this.level = level;
		this.unit = unit;
		this.status = RegistryStatus.ACTIVE;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void edit(String label, List<String> allowedValues, AttributeConstraintsValue constraints, boolean filterable,
			boolean searchable, Instant now) {
		this.label = label;
		this.allowedValues = allowedValues == null ? null : List.copyOf(allowedValues);
		this.constraints = constraints == null || constraints.noLimits() ? null : constraints;
		this.filterable = filterable;
		this.searchable = searchable;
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

	public String getLabel() {
		return label;
	}

	public AttributeDataType getDataType() {
		return dataType;
	}

	public String getUnit() {
		return unit;
	}

	public List<String> getAllowedValues() {
		return allowedValues;
	}

	public AttributeConstraintsValue getConstraints() {
		return constraints;
	}

	public AttributeLevel getLevel() {
		return level;
	}

	public boolean isFilterable() {
		return filterable;
	}

	public boolean isSearchable() {
		return searchable;
	}

	public RegistryStatus getStatus() {
		return status;
	}

	public boolean isActive() {
		return status == RegistryStatus.ACTIVE;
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
