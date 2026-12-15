package dev.vitacatalog.catalogai.backfill;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import dev.vitacatalog.catalogai.api.BackfillSuggestionsApi;
import dev.vitacatalog.catalogai.api.model.BackfillSuggestion;
import dev.vitacatalog.catalogai.api.model.SuggestionDecision;

@RestController
class BackfillSuggestionsController implements BackfillSuggestionsApi {

	private final BackfillResultStore store;

	BackfillSuggestionsController(BackfillResultStore store) {
		this.store = store;
	}

	@Override
	public ResponseEntity<BackfillSuggestion> decideBackfillSuggestion(UUID suggestionId, SuggestionDecision request) {
		SuggestionStatus decision = switch (request.getDecision()) {
			case ACCEPTED -> SuggestionStatus.ACCEPTED;
			case REJECTED -> SuggestionStatus.REJECTED;
		};
		return ResponseEntity.ok(store.decide(suggestionId, decision));
	}

}
