package dev.vitacatalog.catalogai.suggestion;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import dev.vitacatalog.catalogai.api.AttributeSuggestionsApi;
import dev.vitacatalog.catalogai.api.model.AttributeSuggestionRequest;
import dev.vitacatalog.catalogai.api.model.AttributeSuggestionResult;

@RestController
class AttributeSuggestionsController implements AttributeSuggestionsApi {

	private final SuggestionService service;

	AttributeSuggestionsController(SuggestionService service) {
		this.service = service;
	}

	@Override
	public ResponseEntity<AttributeSuggestionResult> suggestAttributes(AttributeSuggestionRequest request) {
		return ResponseEntity.ok(service.suggest(request.getProductType(), request.getLabelText()));
	}

}
