package dev.vitacatalog.legacy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** JSON "for the mobile app". Copied from the pages once, and different ever since (ADR 0008). */
@RestController
public class ProductApiController {

	private final JdbcTemplate jdbc;

	ProductApiController(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@GetMapping("/api/products")
	public List<Map<String, Object>> list(@RequestParam(defaultValue = "") String q,
			@RequestParam(defaultValue = "US") String region) {
		// Includes products without stock. Searches only the start of the name. No paging, just a limit.
		List<Map<String, Object>> result = new ArrayList<>();
		for (Map<String, Object> row : jdbc.queryForList(
				"SELECT * FROM products WHERE status = 'A' AND name ILIKE ? ORDER BY id LIMIT 100", q + "%")) {
			result.add(json(row, region));
		}
		return result;
	}

	@GetMapping("/api/products/{id}")
	public Map<String, Object> detail(@PathVariable int id, @RequestParam(defaultValue = "US") String region) {
		// Discontinued products are gone here, while the page still shows them.
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM products WHERE id = ? AND status = 'A'", id);
		if (rows.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		Map<String, Object> result = json(rows.get(0), region);
		result.put("description", rows.get(0).get("description"));
		result.put("extra", rows.get(0).get("extra"));
		return result;
	}

	private static Map<String, Object> json(Map<String, Object> row, String region) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("id", row.get("id"));
		json.put("SKU", row.get("sku"));
		json.put("name", row.get("name"));
		json.put("brand", row.get("brand"));
		json.put("category", row.get("category"));
		json.put("form", row.get("form"));
		json.put("size", row.get("size_text"));
		json.put("tags", row.get("tags") == null ? "" : row.get("tags"));
		// Any sale price wins, even zero or one above the normal price. Regions without a price get the US amount.
		Object price = row.get("sale_price_us") != null ? row.get("sale_price_us") : row.get("price_us");
		String currency = "USD";
		if (region.equals("CA")) {
			price = row.get("price_ca") != null ? row.get("price_ca") : row.get("price_us");
			currency = "CAD";
		}
		else if (region.equals("UK")) {
			price = row.get("price_uk") != null ? row.get("price_uk") : row.get("price_us");
			currency = "GBP";
		}
		json.put("price", price.toString());
		json.put("currency", currency);
		json.put("in_stock", (Integer) row.get("stock") > 0 ? "Y" : "N");
		return json;
	}

}
