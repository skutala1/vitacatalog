package dev.vitacatalog.legacy;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/**
 * Back office: products, prices and stock in one form. No transactions and no version check, so the last save wins
 * (ADR 0008). Never log the form.
 */
@Controller
public class AdminController {

	private static final String[] FIELDS = { "sku", "name", "brand", "category", "form", "size_text", "tags", "extra",
			"description", "price_us", "price_ca", "price_uk", "sale_price_us", "stock", "master_id", "status" };

	private final JdbcTemplate jdbc;

	AdminController(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@GetMapping("/admin/products")
	public String list(Model model) {
		model.addAttribute("products", jdbc.queryForList(
				"SELECT id, sku, name, status, price_us, stock FROM products ORDER BY id"));
		return "admin-products";
	}

	@GetMapping("/admin/products/new")
	public String newForm(Model model) {
		return form(model, null, new HashMap<>(), null);
	}

	@PostMapping("/admin/products")
	public String create(@RequestParam Map<String, String> f, Model model) {
		String error = null;
		if (text(f, "sku") == null || text(f, "name") == null) {
			error = "SKU and name are required";
		}
		else if (!isPrice(text(f, "price_us")) || new BigDecimal(text(f, "price_us")).signum() == 0) {
			error = "US price must be more than 0";
		}
		else if (badNumbers(f)) {
			error = "Prices, stock and master ID must be numbers";
		}
		else if (jdbc.queryForObject("SELECT count(*) FROM products WHERE sku = ?", Integer.class,
				text(f, "sku")) > 0) {
			error = "SKU already exists";
		}
		if (error != null) {
			return form(model, null, f, error);
		}
		// Always pending, whatever the form says.
		Integer id = jdbc.queryForObject("INSERT INTO products (sku, name, brand, category, form, size_text, tags, "
				+ "extra, description, price_us, price_ca, price_uk, sale_price_us, stock, master_id, status) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'P') RETURNING id", Integer.class,
				text(f, "sku"), text(f, "name"), text(f, "brand"), text(f, "category"), text(f, "form"),
				text(f, "size_text"), text(f, "tags"), text(f, "extra"), text(f, "description"), price(f, "price_us"),
				price(f, "price_ca"), price(f, "price_uk"), price(f, "sale_price_us"), stock(f), master(f));
		// Second write without a transaction: if it fails, the product has no warehouse stock.
		jdbc.update("INSERT INTO inventory (product_id, warehouse, qty) VALUES (?, 'EAST', ?)", id, stock(f));
		return "redirect:/admin/products";
	}

	@GetMapping("/admin/products/{id}")
	public String editForm(@PathVariable int id, Model model) {
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM products WHERE id = ?", id);
		if (rows.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return form(model, id, rows.get(0), null);
	}

	@PostMapping("/admin/products/{id}")
	public String update(@PathVariable int id, @RequestParam Map<String, String> f, Model model) {
		if (jdbc.queryForObject("SELECT count(*) FROM products WHERE id = ?", Integer.class, id) == 0) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		// Not the same checks as create: a price of 0 and a SKU that is already used are fine here.
		String error = null;
		if (text(f, "sku") == null || text(f, "name") == null) {
			error = "SKU and name are required";
		}
		else if (!isPrice(text(f, "price_us")) || badNumbers(f)) {
			error = "Prices, stock and master ID must be numbers";
		}
		else if (!List.of("P", "A", "D").contains(f.getOrDefault("status", ""))) {
			error = "Unknown status";
		}
		if (error != null) {
			return form(model, id, f, error);
		}
		// Changes products.stock only. The warehouses keep their own numbers.
		jdbc.update("UPDATE products SET sku = ?, name = ?, brand = ?, category = ?, form = ?, size_text = ?, "
				+ "tags = ?, extra = ?, description = ?, price_us = ?, price_ca = ?, price_uk = ?, sale_price_us = ?, "
				+ "stock = ?, master_id = ?, status = ?, updated = now() WHERE id = ?",
				text(f, "sku"), text(f, "name"), text(f, "brand"), text(f, "category"), text(f, "form"),
				text(f, "size_text"), text(f, "tags"), text(f, "extra"), text(f, "description"), price(f, "price_us"),
				price(f, "price_ca"), price(f, "price_uk"), price(f, "sale_price_us"), stock(f), master(f),
				f.get("status"), id);
		return "redirect:/admin/products";
	}

	/** A refused form comes back with a message and status 200, as it always has. */
	private static String form(Model model, Integer id, Map<String, ?> values, String error) {
		Map<String, Object> p = new HashMap<>();
		for (String field : FIELDS) {
			p.put(field, values.get(field));
		}
		model.addAttribute("id", id);
		model.addAttribute("p", p);
		model.addAttribute("error", error);
		return "admin-product";
	}

	private static String text(Map<String, String> f, String field) {
		String value = f.get(field);
		return value == null || value.isBlank() ? null : value.trim();
	}

	private static boolean isPrice(String value) {
		return value != null && value.matches("[0-9]{1,6}(\\.[0-9]{1,2})?");
	}

	private static boolean badNumbers(Map<String, String> f) {
		for (String field : new String[] { "price_ca", "price_uk", "sale_price_us" }) {
			if (text(f, field) != null && !isPrice(text(f, field))) {
				return true;
			}
		}
		for (String field : new String[] { "stock", "master_id" }) {
			if (text(f, field) != null && !text(f, field).matches("[0-9]{1,6}")) {
				return true;
			}
		}
		return false;
	}

	private static BigDecimal price(Map<String, String> f, String field) {
		return text(f, field) == null ? null : new BigDecimal(text(f, field));
	}

	private static int stock(Map<String, String> f) {
		return text(f, "stock") == null ? 0 : Integer.parseInt(text(f, "stock"));
	}

	private static Integer master(Map<String, String> f) {
		return text(f, "master_id") == null ? null : Integer.valueOf(text(f, "master_id"));
	}

}
