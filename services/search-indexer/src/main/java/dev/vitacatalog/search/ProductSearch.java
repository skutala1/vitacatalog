package dev.vitacatalog.search;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.core5.util.Timeout;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch._types.SortOrder;
import org.opensearch.client.opensearch._types.query_dsl.BoolQuery;
import org.opensearch.client.opensearch._types.query_dsl.Operator;
import org.opensearch.client.opensearch._types.query_dsl.Query;
import org.opensearch.client.opensearch.core.SearchRequest;
import org.opensearch.client.opensearch.core.SearchResponse;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5Options;
import org.opensearch.client.transport.httpclient5.ResponseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import dev.vitacatalog.search.web.ApiException;
import dev.vitacatalog.search.web.ProblemType;

/** Searches the index that the alias points to (ADR 0014). Never logs what was searched for. */
@Component
class ProductSearch {

	/** OpenSearch doesn't page further than this. */
	static final int MAX_RESULTS = 10_000;

	private static final Logger log = LoggerFactory.getLogger(ProductSearch.class);

	/** Every field is optional, and they combine with AND. A product needs all the dietary tags. */
	record Criteria(String text, String brand, String productType, String form, List<String> dietaryTags) {
	}

	record Hit(String productId, ProductDocument product) {
	}

	/** @param more whether there are results after these */
	record Page(List<Hit> hits, boolean more) {
	}

	private final OpenSearchClient client;

	ProductSearch(OpenSearchClient client) {
		// A shopper is waiting: give up sooner than the indexer does.
		var options = ApacheHttpClient5Options.DEFAULT.toBuilder();
		options.setRequestConfig(RequestConfig.custom()
			.setConnectionRequestTimeout(Timeout.ofSeconds(1))
			.setResponseTimeout(Timeout.ofSeconds(3))
			.build());
		this.client = client.withTransportOptions(options.build());
	}

	Page search(Criteria criteria, int offset, int limit) {
		int size = Math.min(limit, MAX_RESULTS - offset);
		var request = new SearchRequest.Builder().index(ProductIndex.ALIAS)
			.query(query(criteria))
			// Best match first. The slug is unique, so that the order is the same for every page.
			.sort(s -> s.score(o -> o.order(SortOrder.Desc)))
			.sort(s -> s.field(f -> f.field("slug").order(SortOrder.Asc)))
			.from(offset)
			.size(size)
			.build();
		SearchResponse<ProductDocument> response;
		try {
			response = client.search(request, ProductDocument.class);
		}
		catch (OpenSearchException ex) {
			// Its message can quote the search text.
			String reason = ex.error().type() + ", status " + ex.status();
			// 404: no index is ready yet.
			if (ex.status() == 404 || ex.status() == 429 || ex.status() >= 500) {
				throw unavailable(reason);
			}
			throw new IllegalStateException("OpenSearch refused a search: " + reason);
		}
		catch (ResponseException ex) {
			throw unavailable("status " + ex.status());
		}
		catch (IOException ex) {
			throw unavailable(ex.getClass().getSimpleName());
		}
		catch (RuntimeException ex) {
			// The client can't read the answer, for example a proxy's error page. The message can quote it.
			throw unavailable("unreadable answer, " + ex.getClass().getSimpleName());
		}
		List<Hit> hits = response.hits().hits().stream().map(hit -> new Hit(hit.id(), hit.source())).toList();
		int next = offset + size;
		return new Page(hits, next < response.hits().total().value() && next < MAX_RESULTS);
	}

	private static Query query(Criteria criteria) {
		var query = new BoolQuery.Builder();
		if (criteria.text() != null) {
			FieldValue text = FieldValue.of(criteria.text());
			// Every word has to be somewhere in the product, with a small typo at most.
			query.must(m -> m.match(t -> t.field("everything")
				.query(text)
				.operator(Operator.And)
				.fuzziness("AUTO")
				.prefixLength(1)
				.maxExpansions(20)));
			// Correct words in the name or brand count more.
			query.should(s -> s.match(t -> t.field("name").query(text).boost(3f)));
			query.should(s -> s.match(t -> t.field("brand").query(text).boost(2f)));
		}
		filters(criteria).forEach(query::filter);
		return query.build().toQuery();
	}

	private static List<Query> filters(Criteria criteria) {
		List<Query> filters = new ArrayList<>();
		addFilter(filters, "brand.exact", criteria.brand());
		addFilter(filters, "productType", criteria.productType());
		addFilter(filters, "form", criteria.form());
		criteria.dietaryTags().forEach(tag -> addFilter(filters, "dietaryTags", tag));
		return filters;
	}

	private static void addFilter(List<Query> filters, String field, String value) {
		if (value != null) {
			filters.add(Query.of(q -> q.term(t -> t.field(field).value(FieldValue.of(value)))));
		}
	}

	private static ApiException unavailable(String reason) {
		log.error("Products can't be searched: {}", reason);
		return new ApiException(ProblemType.SEARCH_UNAVAILABLE, null);
	}

}
