package dev.vitacatalog.catalogai.suggestion;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import dev.vitacatalog.catalogai.api.model.AttributeSuggestionResult;
import dev.vitacatalog.catalogai.catalog.AttributeRegistry;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;
import dev.vitacatalog.catalogai.claude.LabelAnswer;
import dev.vitacatalog.catalogai.claude.LabelReader;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** Turns label text into suggestions for a person to review. Never writes to the catalog (ADR 0010). */
@Service
class SuggestionService {

	private static final Logger log = LoggerFactory.getLogger(SuggestionService.class);

	private final AttributeRegistry registry;

	private final LabelReader reader;

	private final AnswerChecker checker;

	SuggestionService(AttributeRegistry registry, LabelReader reader, AnswerChecker checker) {
		this.registry = registry;
		this.reader = reader;
		this.checker = checker;
	}

	AttributeSuggestionResult suggest(String productType, String labelText) {
		List<AttributeDefinition> attributes = registry.settableAttributes(productType)
			.orElseThrow(() -> ApiException.validation(List
				.of(ApiException.fieldError("/productType", "unknown-product-type", "No product type with this code"))));
		if (attributes.isEmpty()) {
			return new AttributeSuggestionResult(null, List.of(), List.of());
		}
		LabelAnswer answer = reader.read(labelText, attributes);

		Set<String> asked = attributes.stream().map(AttributeDefinition::getCode).collect(Collectors.toSet());
		if (!answer.findings().stream().allMatch(finding -> asked.contains(finding.attributeCode()))) {
			// The schema rules this out. The code isn't passed on, because it could be any text.
			log.error("Claude's answer has an attribute that wasn't asked for");
			throw new ApiException(ProblemType.AI_ANSWER_UNUSABLE, null);
		}

		AnswerChecker.Checked checked = checker.check(answer.findings(), attributes, labelText);
		log.info("Suggested {} attribute values, rejected {}", checked.suggestions().size(), checked.rejected().size());
		return new AttributeSuggestionResult(answer.model(), checked.suggestions(), checked.rejected());
	}

}
