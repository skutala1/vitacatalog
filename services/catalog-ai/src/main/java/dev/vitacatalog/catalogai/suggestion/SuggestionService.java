package dev.vitacatalog.catalogai.suggestion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import dev.vitacatalog.catalogai.api.model.AttributeSuggestion;
import dev.vitacatalog.catalogai.api.model.AttributeSuggestionResult;
import dev.vitacatalog.catalogai.api.model.RejectedSuggestion;
import dev.vitacatalog.catalogai.catalog.AttributeRegistry;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;
import dev.vitacatalog.catalogai.claude.LabelAnswer;
import dev.vitacatalog.catalogai.claude.LabelAnswer.Finding;
import dev.vitacatalog.catalogai.claude.LabelReader;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** Turns label text into suggestions for a person to review. Never writes to the catalog (ADR 0010). */
@Service
class SuggestionService {

	static final String CONFLICTING = "conflicting";

	static final String QUOTE_NOT_IN_LABEL = "quote-not-in-label";

	private static final Logger log = LoggerFactory.getLogger(SuggestionService.class);

	private final AttributeRegistry registry;

	private final LabelReader reader;

	private final AttributeValueValidator validator;

	SuggestionService(AttributeRegistry registry, LabelReader reader, AttributeValueValidator validator) {
		this.registry = registry;
		this.reader = reader;
		this.validator = validator;
	}

	AttributeSuggestionResult suggest(String productType, String labelText) {
		List<AttributeDefinition> attributes = registry.settableAttributes(productType)
			.orElseThrow(() -> ApiException.validation(List
				.of(ApiException.fieldError("/productType", "unknown-product-type", "No product type with this code"))));
		if (attributes.isEmpty()) {
			return new AttributeSuggestionResult(null, List.of(), List.of());
		}
		LabelAnswer answer = reader.read(labelText, attributes);

		Map<String, AttributeDefinition> attributesByCode = attributes.stream()
			.collect(Collectors.toMap(AttributeDefinition::getCode, Function.identity()));
		Map<String, List<Finding>> findingsByCode = answer.findings().stream()
			.collect(Collectors.groupingBy(Finding::attributeCode, TreeMap::new, Collectors.toList()));
		if (!attributesByCode.keySet().containsAll(findingsByCode.keySet())) {
			// The schema rules this out. The code isn't passed on, because it could be any text.
			log.error("Claude's answer has an attribute that wasn't asked for");
			throw new ApiException(ProblemType.AI_ANSWER_UNUSABLE, null);
		}

		String label = collapseWhitespace(labelText);
		List<AttributeSuggestion> suggestions = new ArrayList<>();
		List<RejectedSuggestion> rejected = new ArrayList<>();
		findingsByCode.forEach((code, findings) -> {
			AttributeDefinition attribute = attributesByCode.get(code);
			check(findings, attribute, label).ifPresentOrElse(
					reason -> rejected.add(new RejectedSuggestion(code, reason)),
					() -> suggestions.add(suggestion(attribute, findings.getFirst())));
		});
		log.info("Suggested {} attribute values, rejected {}", suggestions.size(), rejected.size());
		return new AttributeSuggestionResult(answer.model(), suggestions, rejected);
	}

	private Optional<String> check(List<Finding> findings, AttributeDefinition attribute, String label) {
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
