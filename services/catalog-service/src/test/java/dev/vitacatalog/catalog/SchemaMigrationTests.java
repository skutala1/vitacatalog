package dev.vitacatalog.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies the Flyway migrations to real PostgreSQL and checks that the schema enforces the
 * domain model's invariants (docs/catalog-domain-model.md). All data is synthetic.
 * Each test runs in a transaction that is rolled back.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class SchemaMigrationTests {

	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void seedRegistry() {
		jdbc.update("INSERT INTO product_type (code, name) VALUES ('vitamin', 'Vitamin')");
		jdbc.update("""
				INSERT INTO attribute_definition (code, label, data_type, level)
				VALUES ('primary_ingredient', 'Primary ingredient', 'string', 'product')""");
	}

	@Test
	void migrationV2IsApplied() {
		String version = jdbc.queryForObject(
				"SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1",
				String.class);
		assertThat(version).isEqualTo("2");
	}

	@Test
	void newProductGetsDefaults() {
		UUID id = insertProduct("vitamin-d3-softgels");

		var row = jdbc.queryForMap(
				"SELECT lifecycle_state, version, attributes::text AS attrs, cardinality(dietary_tags) AS tags FROM product WHERE id = ?",
				id);
		assertThat(row).containsEntry("lifecycle_state", "draft")
			.containsEntry("version", 0L)
			.containsEntry("attrs", "{}")
			.containsEntry("tags", 0);
	}

	@Nested
	class Products {

		@Test
		void slugIsUnique() {
			insertProduct("vitamin-d3-softgels");
			assertRejected(() -> insertProduct("vitamin-d3-softgels"));
		}

		@Test
		void slugMustBeLowercaseHyphenated() {
			assertRejected(() -> insertProduct("Vitamin_D3"));
		}

		@Test
		void productTypeMustExist() {
			assertRejected(() -> jdbc.update("""
					INSERT INTO product (slug, name, brand, product_type_code, form)
					VALUES ('fish-oil', 'Fish Oil', 'Vitacat Basics', 'no-such-type', 'softgel')"""));
		}

		@Test
		void formMustBeKnown() {
			assertRejected(() -> jdbc.update("""
					INSERT INTO product (slug, name, brand, product_type_code, form)
					VALUES ('magnesium', 'Magnesium', 'Vitacat Basics', 'vitamin', 'lozenge')"""));
		}

		@Test
		void dietaryTagsMustBeKnownValues() {
			jdbc.update("""
					INSERT INTO product (slug, name, brand, product_type_code, form, dietary_tags)
					VALUES ('vitamin-c', 'Vitamin C', 'Vitacat Basics', 'vitamin', 'tablet', '{vegan,gluten_free}')""");
			assertRejected(() -> jdbc.update("""
					INSERT INTO product (slug, name, brand, product_type_code, form, dietary_tags)
					VALUES ('vitamin-e', 'Vitamin E', 'Vitacat Basics', 'vitamin', 'softgel', '{vegan,keto}')"""));
		}

		@Test
		void attributesMustBeAJsonObject() {
			assertRejected(() -> jdbc.update("""
					INSERT INTO product (slug, name, brand, product_type_code, form, attributes)
					VALUES ('zinc', 'Zinc', 'Vitacat Basics', 'vitamin', 'tablet', '["not","an","object"]')"""));
		}

		@Test
		void productTypeInUseCannotBeDeleted() {
			insertProduct("vitamin-d3-softgels");
			assertRejected(() -> jdbc.update("DELETE FROM product_type WHERE code = 'vitamin'"));
		}

	}

	@Nested
	class Variants {

		@Test
		void skuIsUniqueAcrossProducts() {
			UUID first = insertProduct("vitamin-d3-softgels");
			UUID second = insertProduct("vitamin-d3-gummies");
			insertVariant(first, "VC-000123-120", "120");
			assertRejected(() -> insertVariant(second, "VC-000123-120", "60"));
		}

		@Test
		void skuMustBeUppercaseHyphenated() {
			UUID product = insertProduct("vitamin-d3-softgels");
			assertRejected(() -> insertVariant(product, "vc-000123", "120"));
		}

		@Test
		void packQuantityMustBePositive() {
			UUID product = insertProduct("vitamin-d3-softgels");
			assertRejected(() -> insertVariant(product, "VC-000123-0", "0"));
		}

		@Test
		void productWithVariantsCannotBeDeletedDirectly() {
			UUID product = insertProduct("vitamin-d3-softgels");
			insertVariant(product, "VC-000123-120", "120");
			assertRejected(() -> jdbc.update("DELETE FROM product WHERE id = ?", product));
		}

	}

	@Nested
	class AttributeRegistry {

		@Test
		void enumRequiresAllowedValues() {
			assertRejected(() -> jdbc.update("""
					INSERT INTO attribute_definition (code, label, data_type, level)
					VALUES ('flavor', 'Flavor', 'enum', 'variant')"""));
			jdbc.update("""
					INSERT INTO attribute_definition (code, label, data_type, level, allowed_values)
					VALUES ('flavor', 'Flavor', 'enum', 'variant', '{unflavored,vanilla,chocolate}')""");
		}

		@Test
		void allowedValuesOnlyForEnumAndStringList() {
			assertRejected(() -> jdbc.update("""
					INSERT INTO attribute_definition (code, label, data_type, level, allowed_values)
					VALUES ('capsule_count', 'Capsule count', 'integer', 'variant', '{one,two}')"""));
		}

		@Test
		void unitOnlyForNumbers() {
			jdbc.update("""
					INSERT INTO attribute_definition (code, label, data_type, level, unit)
					VALUES ('potency_per_serving', 'Potency per serving', 'decimal', 'product', 'mg')""");
			assertRejected(() -> jdbc.update("""
					INSERT INTO attribute_definition (code, label, data_type, level, unit)
					VALUES ('origin', 'Origin', 'string', 'product', 'mg')"""));
		}

		@Test
		void codeMustBeSnakeCase() {
			assertRejected(() -> jdbc.update("""
					INSERT INTO attribute_definition (code, label, data_type, level)
					VALUES ('PrimaryIngredient', 'Primary ingredient', 'string', 'product')"""));
		}

		@Test
		void attributeListedByAProductTypeCannotBeDeleted() {
			jdbc.update("""
					INSERT INTO product_type_attribute (product_type_code, attribute_code, required)
					VALUES ('vitamin', 'primary_ingredient', true)""");
			assertRejected(() -> jdbc.update("DELETE FROM attribute_definition WHERE code = 'primary_ingredient'"));
		}

		@Test
		void attributeCanBeListedOncePerProductType() {
			jdbc.update("""
					INSERT INTO product_type_attribute (product_type_code, attribute_code, required)
					VALUES ('vitamin', 'primary_ingredient', true)""");
			assertRejected(() -> jdbc.update("""
					INSERT INTO product_type_attribute (product_type_code, attribute_code, required)
					VALUES ('vitamin', 'primary_ingredient', false)"""));
		}

	}

	private UUID insertProduct(String slug) {
		return jdbc.queryForObject("""
				INSERT INTO product (slug, name, brand, product_type_code, form)
				VALUES (?, 'Synthetic Product', 'Vitacat Basics', 'vitamin', 'softgel')
				RETURNING id""", UUID.class, slug);
	}

	private void insertVariant(UUID productId, String sku, String packQuantity) {
		jdbc.update("""
				INSERT INTO variant (product_id, sku, pack_quantity, pack_unit)
				VALUES (?, ?, ?::numeric, 'count')""", productId, sku, packQuantity);
	}

	/**
	 * Runs the statement in a savepoint so the surrounding test transaction stays usable
	 * after PostgreSQL rejects it.
	 */
	private void assertRejected(Runnable statement) {
		jdbc.execute("SAVEPOINT expect_rejection");
		assertThatThrownBy(statement::run).isInstanceOf(DataIntegrityViolationException.class);
		jdbc.execute("ROLLBACK TO SAVEPOINT expect_rejection");
	}

}
