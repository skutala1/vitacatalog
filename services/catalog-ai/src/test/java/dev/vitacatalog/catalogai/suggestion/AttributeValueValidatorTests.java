package dev.vitacatalog.catalogai.suggestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.vitacatalog.catalogai.catalog.client.model.AttributeConstraints;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDataType;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;

import tools.jackson.databind.json.JsonMapper;

/** What {@code SuggestionApiTests} doesn't reach; catalog-service tests the same rules in full. */
class AttributeValueValidatorTests {

	private final AttributeValueValidator validator = new AttributeValueValidator();

	@Test
	void listItemsAreCheckedOneByOne() {
		var definition = new AttributeDefinition().dataType(AttributeDataType.STRING_LIST).allowedValues(Set.of("a", "b"));

		assertThat(check("[\"a\",\"b\"]", definition)).isNull();
		assertThat(check("[\"a\",\"c\"]", definition)).isEqualTo("not-allowed-value");
		assertThat(check("[1]", definition)).isEqualTo("type-mismatch");
		assertThat(check("\"a\"", definition)).isEqualTo("type-mismatch");
	}

	@Test
	void slowPatternsAreStopped() {
		var definition = new AttributeDefinition().dataType(AttributeDataType.STRING)
			.constraints(new AttributeConstraints().pattern("(.*a){12}"));

		assertThat(check('"' + "a".repeat(30) + "b" + '"', definition)).isEqualTo("pattern-timeout");
	}

	private String check(String json, AttributeDefinition definition) {
		return validator.check(new JsonMapper().readTree(json), definition).orElse(null);
	}

}
