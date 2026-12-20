package dev.vitacatalog.catalogai.search;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import dev.vitacatalog.catalogai.search.client.ProductsApi;
import dev.vitacatalog.catalogai.search.client.model.QuestionSources;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** Reads the sources for a question from search-indexer (ADR 0017). Only active products are in its index. */
@Component
public class SearchIndex {

	private static final Logger log = LoggerFactory.getLogger(SearchIndex.class);

	private final ProductsApi products;

	SearchIndex(ProductsApi products) {
		this.products = products;
	}

	/** @return empty if the product isn't in the index */
	public Optional<QuestionSources> questionSources(UUID productId, String question) {
		try {
			QuestionSources sources = products.findQuestionSources(productId, question).getBody();
			if (sources == null) {
				log.error("search-indexer answered without a body");
				throw unavailable();
			}
			return Optional.of(sources);
		}
		catch (RestClientResponseException ex) {
			if (ex.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
				return Optional.empty();
			}
			log.error("search-indexer answered with status {}", ex.getStatusCode().value());
			throw unavailable();
		}
		// Never logs the exception's message: it contains the URL, and with it the question.
		catch (RestClientException ex) {
			log.error("search-indexer can't be called: {}", ex.getMostSpecificCause().getClass().getName());
			throw unavailable();
		}
	}

	private static ApiException unavailable() {
		return new ApiException(ProblemType.SEARCH_UNAVAILABLE, null);
	}

}
