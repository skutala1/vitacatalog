package dev.vitacatalog.catalogai.suggestion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import dev.vitacatalog.catalogai.api.model.AttributeSuggestion;
import dev.vitacatalog.catalogai.api.model.RejectedSuggestion;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;
import dev.vitacatalog.catalogai.claude.LabelAnswer.Finding;

/** Decides which of Claude's findings a person gets to see (ADR 0010). */
@Component
public class AnswerChecker {

	static final String CONFLICTING = "conflicting";

	static final String QUOTE_NOT_IN_LABEL = "quote-not-in-label";

	static final String UNKNOWN_ATTRIBUTE = "unknown-attribute";

	/** Both sorted by attribute code. */
	public record Checked(List<AttributeSuggestion> suggestions, List<RejectedSuggestion> rejected) {
	}

	private final AttributeValueValidator validator;

	AnswerChecker(AttributeValueValidator validator) {
		this.validator = validator;
	}

	public Checked check(List<Finding> findings, List<AttributeDefinition> attributes, String labelText) {
		Map<String, AttributeDefinition> attributesByCode = attributes.stream()
			.collect(Collectors.toMap(AttributeDefinition::getCode, Function.identity()));
		Map<String, List<Finding>> findingsByCode = findings.stream()
			.collect(Collectors.groupingBy(Finding::attributeCode, TreeMap::new, Collectors.toList()));
		String label = collapseWhitespace(labelText);

		List<AttributeSuggestion> suggestions = new ArrayList<>();
		List<RejectedSuggestion> rejected = new ArrayList<>();
		findingsByCode.forEach((code, values) -> {
			AttributeDefinition attribute = attributesByCode.get(code);
			problem(values, attribute, label).ifPresentOrElse(
					reason -> rejected.add(new RejectedSuggestion(code, reason)),
					() -> suggestions.add(suggestion(attribute, values.getFirst())));
		});
		return new Checked(suggestions, rejected);
	}

	private Optional<String> problem(List<Finding> findings, AttributeDefinition attribute, String label) {
		if (attribute == null) {
			return Optional.of(UNKNOWN_ATTRIBUTE);
		}
		if (findings.size() > 1) {
			return Optional.of(CONFLICTING);
		}
		String quote = collapseWhitespace(findings.getFirst().quote());
		if (quote.isEmpty() || !label.contains(quote)) {
			return Optional.of(QUOTE_NOT_IN_LABEL);
		}
		return validator.check(findings.getFirst().value(), attribute);
	}

	private static AttributeSuggestion suggestion(AttributeDefinition attribute, Finding finding) {
		return new AttributeSuggestion(attribute.getCode(),
				AttributeSuggestion.LevelEnum.fromValue(attribute.getLevel().getValue()), finding.value(), finding.quote());
	}

	/** Line breaks in a label are layout, so a quote may run across them. */
	private static String collapseWhitespace(String text) {
		return text.strip().replaceAll("\\s+", " ");
	}

}
