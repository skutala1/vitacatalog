package dev.vitacatalog.legacy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/** Storefront pages. SQL and rules in the controller, on purpose (ADR 0008). */
@Controller
public class ProductPageController {

	private static final int PAGE_SIZE = 10;

	private final JdbcTemplate jdbc;

	ProductPageController(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@GetMapping("/")
	public String home() {
		return "redirect:/products";
	}

	@GetMapping("/products")
	public String list(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String category,
			@RequestParam(defaultValue = "") String sort, @RequestParam(defaultValue = "1") String page,
			@RequestParam(defaultValue = "US") String region, Model model) {
		// Hides products without stock, by the old stock column.
		String sql = "SELECT * FROM products WHERE status = 'A' AND stock > 0";
		List<Object> args = new ArrayList<>();
		if (!q.isBlank()) {
			sql += " AND (name ILIKE ? OR brand ILIKE ? OR description ILIKE ?)";
			String like = "%" + q.trim() + "%";
			args.add(like);
			args.add(like);
			args.add(like);
		}
		if (!category.isBlank()) {
			sql += " AND lower(category) = lower(?)";
			args.add(category.trim());
		}
		// Only fixed text goes into the SQL; values are always bound.
		if (sort.equals("price")) {
			sql += " ORDER BY price_us, id"; // ignores sale prices and the region
		}
		else if (sort.equals("new")) {
			sql += " ORDER BY updated DESC, id DESC";
		}
		else {
			sql += " ORDER BY name, id";
		}
		// Anything that isn't a page number is page 1.
		int pageNo = page.matches("[1-9][0-9]{0,5}") ? Integer.parseInt(page) : 1;
		sql += " LIMIT ? OFFSET ?";
		args.add(PAGE_SIZE + 1);
		args.add((pageNo - 1) * PAGE_SIZE);

		List<Map<String, Object>> rows = jdbc.queryForList(sql, args.toArray());
		boolean more = rows.size() > PAGE_SIZE;
		if (more) {
			rows.remove(PAGE_SIZE);
		}
		for (Map<String, Object> row : rows) {
			row.put("price", price(row, region));
		}
		model.addAttribute("products", rows);
		model.addAttribute("q", q);
		model.addAttribute("category", category);
		model.addAttribute("sort", sort);
		model.addAttribute("region", region(region));
		model.addAttribute("page", pageNo);
		model.addAttribute("more", more);
		return "products";
	}

	@GetMapping("/products/{id}")
	public String detail(@PathVariable int id, @RequestParam(defaultValue = "US") String region, Model model) {
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM products WHERE id = ?", id);
		if (rows.isEmpty() || rows.get(0).get("status").equals("P")) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		Map<String, Object> p = rows.get(0);

		// Availability comes from the warehouses, not from products.stock.
		Integer qty = jdbc.queryForObject("SELECT coalesce(sum(qty), 0) FROM inventory WHERE product_id = ?",
				Integer.class, id);
		String availability;
		if (p.get("status").equals("D")) {
			availability = "No longer available";
		}
		else if (qty <= 0) {
			availability = "Out of stock";
		}
		else if (qty < 5) {
			availability = "Only " + qty + " left";
		}
		else {
			availability = "In stock";
		}

		// "Other sizes": whatever shares a master. That includes other flavors.
		Object master = p.get("master_id") == null ? p.get("id") : p.get("master_id");
		model.addAttribute("sizes", jdbc.queryForList("SELECT id, name, size_text FROM products "
				+ "WHERE (id = ? OR master_id = ?) AND id <> ? AND status = 'A' ORDER BY id", master, master, id));
		model.addAttribute("p", p);
		model.addAttribute("price", price(p, region));
		model.addAttribute("availability", availability);
		model.addAttribute("region", region(region));
		return "product";
	}

	private static String region(String region) {
		return region.equalsIgnoreCase("CA") ? "CA" : region.equalsIgnoreCase("UK") ? "UK" : "US";
	}

	/** Not the same rules as ProductApiController. Keep it that way (ADR 0008). */
	private static String price(Map<String, Object> p, String region) {
		BigDecimal us = (BigDecimal) p.get("price_us");
		if (region(region).equals("CA")) {
			BigDecimal ca = (BigDecimal) p.get("price_ca");
			if (ca == null) {
				ca = us.multiply(new BigDecimal("1.35")).setScale(2, RoundingMode.HALF_UP);
			}
			return "CAD " + ca;
		}
		if (region(region).equals("UK")) {
			BigDecimal uk = (BigDecimal) p.get("price_uk");
			if (uk == null) {
				return "Not sold in your region";
			}
			return "GBP " + uk;
		}
		BigDecimal sale = (BigDecimal) p.get("sale_price_us");
		if (sale != null && sale.signum() > 0 && sale.compareTo(us) < 0) {
			return "USD " + sale;
		}
		return "USD " + us;
	}

}
