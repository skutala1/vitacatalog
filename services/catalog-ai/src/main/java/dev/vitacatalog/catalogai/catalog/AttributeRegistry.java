package dev.vitacatalog.catalogai.catalog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import dev.vitacatalog.catalogai.catalog.client.AttributeDefinitionsApi;
import dev.vitacatalog.catalogai.catalog.client.ProductTypesApi;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinitionPage;
import dev.vitacatalog.catalogai.catalog.client.model.ProductTypeAttribute;
import dev.vitacatalog.catalogai.catalog.client.model.RegistryStatus;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** Reads the attribute registry from catalog-service. */
@Component
public class AttributeRegistry {

	private static final Logger log = LoggerFactory.getLogger(AttributeRegistry.class);

	private static final int PAGE_SIZE = 100;

	private final ProductTypesApi productTypes;

	private final AttributeDefinitionsApi definitions;

	AttributeRegistry(ProductTypesApi productTypes, AttributeDefinitionsApi definitions) {
		this.productTypes = productTypes;
		this.definitions = definitions;
	}

	/**
	 * The attributes that products and variants of this type can be given, sorted by code. Deprecated ones are left
	 * out, because catalog-service refuses new values for them.
	 *
	 * @return empty if there is no such product type
	 */
	public Optional<List<AttributeDefinition>> settableAttributes(String productType) {
		return attributeCodes(productType).map(codes -> codes.isEmpty() ? List.of() : activeDefinitions(codes));
	}

	private List<AttributeDefinition> activeDefinitions(Set<String> codes) {
		try {
			// Sorted here, not trusted to catalog-service: they start the cached prompt prefix, and another order would
			// mean a new cache entry for every label.
			return activeDefinitions().stream()
				.filter(definition -> codes.contains(definition.getCode()))
				.sorted(Comparator.comparing(AttributeDefinition::getCode))
				.toList();
		}
		catch (RestClientException ex) {
			throw unavailable(ex);
		}
	}

	private Optional<Set<String>> attributeCodes(String productType) {
		try {
			return Optional.of(productTypes.getProductType(productType).getBody().getAttributes().stream()
				.map(ProductTypeAttribute::getAttributeCode)
				.collect(Collectors.toSet()));
		}
		catch (RestClientResponseException ex) {
			if (ex.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
				return Optional.empty();
			}
			throw unavailable(ex);
		}
		catch (RestClientException ex) {
			throw unavailable(ex);
		}
	}

	private List<AttributeDefinition> activeDefinitions() {
		List<AttributeDefinition> found = new ArrayList<>();
		String cursor = null;
		do {
			AttributeDefinitionPage page = definitions
				.listAttributeDefinitions(null, RegistryStatus.ACTIVE, PAGE_SIZE, cursor)
				.getBody();
			found.addAll(page.getItems());
			cursor = page.getNextCursor();
		}
		while (cursor != null);
		return found;
	}

	/** Never logs the exception's message: it contains the URL, and with it the submitted product type. */
	private static ApiException unavailable(RestClientException ex) {
		if (ex instanceof RestClientResponseException response) {
			log.error("catalog-service answered with status {}", response.getStatusCode().value());
		}
		else {
			log.error("catalog-service can't be called: {}", ex.getMostSpecificCause().getClass().getName());
		}
		return new ApiException(ProblemType.CATALOG_UNAVAILABLE, null);
	}

}
