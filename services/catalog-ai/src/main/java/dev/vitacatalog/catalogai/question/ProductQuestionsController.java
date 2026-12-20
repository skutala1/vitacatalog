package dev.vitacatalog.catalogai.question;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import dev.vitacatalog.catalogai.api.ProductQuestionsApi;
import dev.vitacatalog.catalogai.api.model.Citation;
import dev.vitacatalog.catalogai.api.model.ProductAnswer;
import dev.vitacatalog.catalogai.api.model.ProductAnswer.OutcomeEnum;
import dev.vitacatalog.catalogai.api.model.ProductQuestion;
import dev.vitacatalog.catalogai.claude.QuestionAnswer;
import dev.vitacatalog.catalogai.claude.QuestionAnswer.Outcome;
import dev.vitacatalog.catalogai.claude.QuestionReader;
import dev.vitacatalog.catalogai.search.SearchIndex;
import dev.vitacatalog.catalogai.search.client.model.Product;
import dev.vitacatalog.catalogai.search.client.model.QuestionSources;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** Shoppers' questions about a product (ADR 0017). Nothing is stored, and neither question nor answer is logged. */
@RestController
class ProductQuestionsController implements ProductQuestionsApi {

	/** Written by us, so that no question can make Claude write the text a shopper sees instead of an answer. */
	static final Map<Outcome, String> FIXED_TEXTS = Map.of(
			Outcome.NOT_IN_SOURCES, "The product information doesn't answer this question.",
			Outcome.ASK_A_PROFESSIONAL,
			"We can't answer questions about health or medicines. Please ask a pharmacist or doctor.",
			Outcome.OFF_TOPIC, "We can only answer questions about the products in this shop.");

	private static final Map<Outcome, OutcomeEnum> OUTCOMES = Map.of(Outcome.ANSWERED, OutcomeEnum.ANSWERED,
			Outcome.NOT_IN_SOURCES, OutcomeEnum.NOT_IN_SOURCES, Outcome.ASK_A_PROFESSIONAL,
			OutcomeEnum.ASK_A_PROFESSIONAL, Outcome.OFF_TOPIC, OutcomeEnum.OFF_TOPIC);

	private final SearchIndex search;

	private final QuestionReader reader;

	ProductQuestionsController(SearchIndex search, QuestionReader reader) {
		this.search = search;
		this.reader = reader;
	}

	@Override
	public ResponseEntity<ProductAnswer> answerProductQuestion(ProductQuestion request) {
		QuestionSources sources = search.questionSources(request.getProductId(), request.getQuestion())
			.orElseThrow(() -> new ApiException(ProblemType.NOT_FOUND, null));
		List<Product> products = new ArrayList<>();
		products.add(sources.getProduct());
		products.addAll(sources.getRelated());
		QuestionAnswer answer = reader.answer(products, request.getQuestion());
		if (answer.outcome() != Outcome.ANSWERED) {
			return ResponseEntity.ok(new ProductAnswer(OUTCOMES.get(answer.outcome()), FIXED_TEXTS.get(answer.outcome()),
					List.of()));
		}
		List<Citation> citations = answer.citations().stream().map(citation -> {
			Product product = products.get(citation.source());
			return new Citation(product.getId(), product.getSlug(), product.getName(), citation.quote());
		}).toList();
		return ResponseEntity.ok(new ProductAnswer(OutcomeEnum.ANSWERED, answer.text(), citations));
	}

}
