package dev.vitacatalog.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Pins what the back office does today. Quirk numbers: README.md. */
class AdminQuirksTests extends LegacyTestSupport {

	@Test
	void quirk8CreateMakesAPendingProductWithStockInBothPlaces() {
		assertThat(adminPost("/admin/products", "sku", "NEW-1", "name", "New Product", "price_us", "12.50", "stock", "7",
				"status", "A"))
			.hasStatus(HttpStatus.FOUND)
			.hasRedirectedUrl("/admin/products");
		Map<String, Object> p = jdbc.queryForMap("SELECT * FROM products WHERE sku = 'NEW-1'");
		assertThat(p).containsEntry("status", "P").containsEntry("stock", 7);
		assertThat((Integer) p.get("id")).isGreaterThanOrEqualTo(1000);
		assertThat(warehouseStock((Integer) p.get("id"))).isEqualTo(7);
	}

	@Test
	void quirk8EditingStockLeavesTheWarehousesAlone() {
		assertThat(edit("stock", "500")).hasStatus(HttpStatus.FOUND);
		assertThat(jdbc.queryForObject("SELECT stock FROM products WHERE id = 1", Integer.class)).isEqualTo(500);
		assertThat(warehouseStock(1)).isEqualTo(40);
	}

	@Test
	void quirk9CreateAndEditCheckDifferentThings() {
		assertThat(adminPost("/admin/products", "sku", "SW-D3-120", "name", "Copy", "price_us", "1")).hasStatusOk()
			.bodyText().contains("SKU already exists");
		assertThat(adminPost("/admin/products", "sku", "NEW-2", "name", "Free", "price_us", "0")).hasStatusOk()
			.bodyText().contains("US price must be more than 0");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM products", Integer.class)).isEqualTo(12);

		assertThat(edit("sku", "SW-D3-120")).hasStatus(HttpStatus.FOUND);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM products WHERE sku = 'SW-D3-120'", Integer.class))
			.isEqualTo(2);
		assertThat(edit("price_us", "0")).hasStatus(HttpStatus.FOUND);
		assertThat(jdbc.queryForObject("SELECT price_us FROM products WHERE id = 1", String.class)).isEqualTo("0.00");
	}

	@Test
	void quirk10TheLastSaveWins() {
		edit("name", "First");
		edit("name", "Second"); // sent by somebody who never saw "First"
		assertThat(jdbc.queryForObject("SELECT name FROM products WHERE id = 1", String.class)).isEqualTo("Second");
	}

	@ParameterizedTest
	@CsvSource({ "price_us, abc", "price_us, -1", "price_ca, 1e9", "price_uk, 1.234", "sale_price_us, 12345678",
			"stock, 1.5", "stock, 99999999999", "master_id, x", "status, X", "name, ' '" })
	void quirk11RefusedFormsComeBackWithStatus200(String field, String value) {
		assertThat(edit(field, value)).hasStatusOk().bodyText().contains("class=\"error\"");
		assertThat(jdbc.queryForObject("SELECT name FROM products WHERE id = 1", String.class))
			.isEqualTo("Vitamin D3 Softgels");
	}

	@Test
	void quirk13EditReplacesEveryFieldAndChecksNoRelations() {
		assertThat(edit("master_id", "1")).hasStatus(HttpStatus.FOUND); // its own master
		assertThat(edit("master_id", "999")).hasStatus(HttpStatus.FOUND); // doesn't exist
		assertThat(edit("sale_price_us", "99")).hasStatus(HttpStatus.FOUND); // above the normal price
		Map<String, Object> p = jdbc.queryForMap("SELECT * FROM products WHERE id = 1");
		assertThat(p.get("sale_price_us")).hasToString("99.00");
		// The form above has no brand, no master ID and no stock.
		assertThat(p).containsEntry("brand", null).containsEntry("master_id", null).containsEntry("stock", 0);

		edit("master_id", "999");
		assertThat(jdbc.queryForObject("SELECT master_id FROM products WHERE id = 1", Integer.class)).isEqualTo(999);
	}

	@Test
	void listAndFormsShowEveryStatus() {
		assertThat(adminGet("/admin/products")).hasStatusOk().bodyText()
			.contains("Multivitamin Gummies", "Algae Omega Softgels");
		assertThat(adminGet("/admin/products/11")).hasStatusOk().bodyText().contains("value=\"SW-GUM-60\"");
		assertThat(adminGet("/admin/products/new")).hasStatusOk();
		assertThat(adminGet("/admin/products/999")).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(adminPost("/admin/products/999", "sku", "X", "name", "X")).hasStatus(HttpStatus.NOT_FOUND);
	}

	/** Saves product 1 with one field changed. */
	private MvcTestResult edit(String field, String value) {
		var fields = new LinkedHashMap<>(
				Map.of("sku", "SW-D3-60", "name", "Vitamin D3 Softgels", "price_us", "10.00", "status", "A"));
		fields.put(field, value);
		return adminPost("/admin/products/1",
				fields.entrySet().stream().flatMap(e -> Stream.of(e.getKey(), e.getValue()))
					.toArray(String[]::new));
	}

	private Integer warehouseStock(int id) {
		return jdbc.queryForObject("SELECT sum(qty) FROM inventory WHERE product_id = ?", Integer.class, id);
	}

}
