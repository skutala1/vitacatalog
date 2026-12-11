package dev.vitacatalog.catalog.registry;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AttributeValueValidatorTests {

	private final AttributeValueValidator validator = new AttributeValueValidator();

	private final JsonMapper json = JsonMapper.builder().build();

	@Test
	void checksDataTypes() {
		assertThat(check("\"text\"", AttributeDataType.STRING)).isEmpty();
		assertThat(check("12", AttributeDataType.STRING)).contains("type-mismatch");
		assertThat(check("12", AttributeDataType.INTEGER)).isEmpty();
		assertThat(check("12.5", AttributeDataType.INTEGER)).contains("type-mismatch");
		assertThat(check("12.5", AttributeDataType.DECIMAL)).isEmpty();
		assertThat(check("true", AttributeDataType.BOOLEAN)).isEmpty();
		assertThat(check("\"true\"", AttributeDataType.BOOLEAN)).contains("type-mismatch");
		assertThat(check("[\"a\",\"b\"]", AttributeDataType.STRING_LIST)).isEmpty();
		assertThat(check("[\"a\",1]", AttributeDataType.STRING_LIST)).contains("type-mismatch");
	}

	@Test
	void checksAllowedValues() {
		List<String> flavors = List.of("vanilla", "chocolate");
		assertThat(validator.check(node("\"vanilla\""), AttributeDataType.ENUM, flavors, null)).isEmpty();
		assertThat(validator.check(node("\"mint\""), AttributeDataType.ENUM, flavors, null)).contains("not-allowed-value");
		assertThat(validator.check(node("[\"vanilla\",\"mint\"]"), AttributeDataType.STRING_LIST, flavors, null))
			.contains("not-allowed-value");
	}

	@Test
	void checksConstraints() {
		var range = new AttributeConstraintsValue(BigDecimal.ONE, BigDecimal.TEN, null, null);
		assertThat(validator.check(node("10"), AttributeDataType.DECIMAL, null, range)).isEmpty();
		assertThat(validator.check(node("10.01"), AttributeDataType.DECIMAL, null, range)).contains("out-of-range");

		var text = new AttributeConstraintsValue(null, null, 5, "[A-Z]+");
		assertThat(validator.check(node("\"ABC\""), AttributeDataType.STRING, null, text)).isEmpty();
		assertThat(validator.check(node("\"ABCDEF\""), AttributeDataType.STRING, null, text)).contains("too-long");
		assertThat(validator.check(node("\"abc\""), AttributeDataType.STRING, null, text)).contains("pattern-mismatch");
	}

	@Test
	void catastrophicPatternIsCutOffByTheTimeLimit() {
		var evil = new AttributeConstraintsValue(null, null, null, "(.*a){12}");
		// Polynomial backtracking: about 13 s without the time limit on JDK 21.
		String input = "\"" + "a".repeat(30) + "b\"";

		long start = System.nanoTime();
		Optional<String> result = validator.check(node(input), AttributeDataType.STRING, null, evil);

		assertThat(result).contains("pattern-timeout");
		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
	}

	private Optional<String> check(String value, AttributeDataType type) {
		return validator.check(node(value), type, null, null);
	}

	private JsonNode node(String value) {
		return json.readTree(value);
	}

}
