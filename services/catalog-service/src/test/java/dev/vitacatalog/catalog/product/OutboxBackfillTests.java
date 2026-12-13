package dev.vitacatalog.catalog.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import dev.vitacatalog.catalog.TestcontainersConfiguration;

/** V2 on a database that already has products: each one is queued once (ADR 0011). Uses a schema of its own. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OutboxBackfillTests {

	private static final String SCHEMA = "outbox_backfill";

	@Autowired
	DataSource dataSource;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void existingProductsAreQueuedOldestFirst() {
		migrateTo("1");
		jdbc.update("INSERT INTO outbox_backfill.product_type (code, name) VALUES ('vitamin', 'Vitamin')");
		UUID newer = insertProduct("newer", "2026-01-02T00:00:00Z");
		UUID older = insertProduct("older", "2026-01-01T00:00:00Z");

		migrateTo("2");

		List<UUID> queued = jdbc.queryForList("SELECT product_id FROM outbox_backfill.product_outbox ORDER BY id", UUID.class);
		assertThat(queued).containsExactly(older, newer);
	}

	private void migrateTo(String version) {
		Flyway.configure().dataSource(dataSource).schemas(SCHEMA).target(version).load().migrate();
	}

	private UUID insertProduct(String slug, String createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO outbox_backfill.product (slug, name, brand, product_type_code, form, created_at)
				VALUES (?, 'Synthetic', 'Vitacat Basics', 'vitamin', 'tablet', ?::timestamptz) RETURNING id""",
				UUID.class, slug, createdAt);
	}

}
