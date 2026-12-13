package dev.vitacatalog.catalogai.claude;

import java.util.List;

import tools.jackson.databind.JsonNode;

/**
 * What Claude found in a label, unchecked.
 *
 * @param model the model that answered: a fallback model if the configured one declined
 */
public record LabelAnswer(String model, List<Finding> findings) {

	public record Finding(String attributeCode, JsonNode value, String quote) {
	}

}
