package dev.vitacatalog.catalog;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Deliberately vulnerable, to prove that CodeQL blocks it. Never merge. */
@RestController
class CiProofController {

	private final JdbcTemplate jdbc;

	CiProofController(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@GetMapping("/ci-proof")
	List<Map<String, Object>> find(@RequestParam String name) {
		return jdbc.queryForList("select id from product where name = '" + name + "'");
	}

}
