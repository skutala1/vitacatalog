package dev.vitacatalog.catalog.registry;

import java.util.List;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Component;

/**
 * Read-only checks for "is this registry entry in use?". Native SQL because they look inside the
 * JSONB {@code attributes} of products and variants.
 * <p>
 * {@code jsonb_exists(attributes, code)} is the function form of {@code attributes ? code}: the
 * operator's question mark would clash with JDBC parameter markers. The function form doesn't use the
 * GIN index; these are rare admin checks, so a scan is acceptable for now.
 */
@Component
class AttributeUsage {

	private final EntityManager em;

	AttributeUsage(EntityManager em) {
		this.em = em;
	}

	boolean productTypeHasProducts(String productTypeCode) {
		return exists("SELECT EXISTS (SELECT 1 FROM product WHERE product_type_code = :type)", "type", productTypeCode);
	}

	boolean isListedByAnyProductType(String attributeCode) {
		return exists("SELECT EXISTS (SELECT 1 FROM product_type_attribute WHERE attribute_code = :code)", "code",
				attributeCode);
	}

	boolean hasStoredValues(String attributeCode) {
		return exists("""
				SELECT EXISTS (SELECT 1 FROM product WHERE jsonb_exists(attributes, :code))
				    OR EXISTS (SELECT 1 FROM variant WHERE jsonb_exists(attributes, :code))""", "code", attributeCode);
	}

	/** Whether any product of the type, or any variant of such a product, holds a value for the attribute. */
	boolean typeHasStoredValues(String productTypeCode, String attributeCode) {
		Object result = em.createNativeQuery("""
				SELECT EXISTS (SELECT 1 FROM product p
				               WHERE p.product_type_code = :type AND jsonb_exists(p.attributes, :code))
				    OR EXISTS (SELECT 1 FROM variant v JOIN product p ON p.id = v.product_id
				               WHERE p.product_type_code = :type AND jsonb_exists(v.attributes, :code))""")
			.setParameter("type", productTypeCode)
			.setParameter("code", attributeCode)
			.getSingleResult();
		return Boolean.TRUE.equals(result);
	}

	/** Distinct stored values of an attribute, each as JSON text, from the table its level lives in. */
	@SuppressWarnings("unchecked")
	List<String> distinctStoredValues(String attributeCode, AttributeLevel level) {
		String table = level == AttributeLevel.PRODUCT ? "product" : "variant";
		return em.createNativeQuery("SELECT DISTINCT CAST(attributes -> :code AS text) FROM " + table
				+ " WHERE jsonb_exists(attributes, :code)")
			.setParameter("code", attributeCode)
			.getResultList();
	}

	private boolean exists(String sql, String param, String value) {
		return Boolean.TRUE.equals(em.createNativeQuery(sql).setParameter(param, value).getSingleResult());
	}

}
