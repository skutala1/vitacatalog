package dev.vitacatalog.catalog.product;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/**
 * A product. It has no variants collection (ADR 0004): variants refer to it by id and are loaded
 * with explicit queries. The product type is a plain code, not an association.
 */
@Entity
@Table(name = "product")
public class ProductEntity {

	@Id
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	private UUID id;

	private String slug;

	private String name;

	private String description;

	private String brand;

	@Column(name = "product_type_code")
	private String productTypeCode;

	private ProductForm form;

	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "dietary_tags")
	private List<String> dietaryTags = new ArrayList<>();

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

	protected ProductEntity() {
	}

	public ProductEntity(Instant now) {
		this.lifecycleState = LifecycleState.DRAFT;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void edit(String slug, String name, String description, String brand, String productTypeCode, ProductForm form,
			Collection<DietaryTag> dietaryTags, Map<String, Object> attributes, Instant now) {
		this.slug = slug;
		this.name = name;
		this.description = description;
		this.brand = brand;
		this.productTypeCode = productTypeCode;
		this.form = form;
		// Enum order, no duplicates: the schema checks values but can't check uniqueness.
		EnumSet<DietaryTag> tags = dietaryTags.isEmpty() ? EnumSet.noneOf(DietaryTag.class) : EnumSet.copyOf(dietaryTags);
		this.dietaryTags = new ArrayList<>(tags.stream().map(DietaryTag::dbValue).toList());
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

	public String getSlug() {
		return slug;
	}

	public String getName() {
		return name;
	}

	public String getDescription() {
		return description;
	}

	public String getBrand() {
		return brand;
	}

	public String getProductTypeCode() {
		return productTypeCode;
	}

	public ProductForm getForm() {
		return form;
	}

	public Set<DietaryTag> getDietaryTags() {
		EnumSet<DietaryTag> tags = EnumSet.noneOf(DietaryTag.class);
		dietaryTags.forEach(t -> tags.add(DietaryTag.fromDb(t)));
		return tags;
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
