package dev.vitacatalog.catalogai.backfill;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import dev.vitacatalog.catalogai.api.model.BackfillItemResult;
import dev.vitacatalog.catalogai.api.model.BackfillResults;
import dev.vitacatalog.catalogai.api.model.BackfillSuggestion;
import dev.vitacatalog.catalogai.api.model.RejectedSuggestion;
import dev.vitacatalog.catalogai.suggestion.AnswerChecker.Checked;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

import tools.jackson.databind.json.JsonMapper;

/** The stored results of jobs, and the decisions about them (ADR 0012). */
@Service
class BackfillResultStore {

	private final BackfillJobRepository jobs;

	private final BackfillItemRepository items;

	private final BackfillResultRepository results;

	private final BackfillSuggestionRepository suggestions;

	private final JsonMapper json;

	private final Clock clock;

	BackfillResultStore(BackfillJobRepository jobs, BackfillItemRepository items, BackfillResultRepository results,
			BackfillSuggestionRepository suggestions, JsonMapper json, Clock clock) {
		this.jobs = jobs;
		this.items = items;
		this.results = results;
		this.suggestions = suggestions;
		this.json = json;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<BackfillItemEntity> itemsWithoutResult(UUID jobId) {
		List<BackfillItemEntity> all = items.findByJobIdOrderByProductId(jobId);
		Set<UUID> done = results.findByItemIdIn(ids(all))
			.stream()
			.map(BackfillResultEntity::getItemId)
			.collect(Collectors.toSet());
		return all.stream().filter(item -> !done.contains(item.getId())).toList();
	}

	@Transactional
	public void saveRead(UUID itemId, String model, Checked checked) {
		Instant now = clock.instant();
		results.save(new BackfillResultEntity(itemId, ItemOutcome.READ, model, checked.rejected()
			.stream()
			.map(answer -> new RejectedAnswer(answer.getAttributeCode(), answer.getReason()))
			.toList(), now));
		suggestions.saveAll(checked.suggestions()
			.stream()
			.map(found -> new BackfillSuggestionEntity(itemId, found.getAttributeCode(), found.getLevel().getValue(),
					json.writeValueAsString(found.getValue()), found.getQuote(), now))
			.toList());
	}

	@Transactional
	public void saveWithoutAnswer(UUID itemId, ItemOutcome outcome) {
		results.save(new BackfillResultEntity(itemId, outcome, null, List.of(), clock.instant()));
	}

	@Transactional(readOnly = true)
	public BackfillResults read(UUID jobId) {
		if (!jobs.existsById(jobId)) {
			throw new ApiException(ProblemType.NOT_FOUND, null);
		}
		List<BackfillItemEntity> all = items.findByJobIdOrderByProductId(jobId);
		Map<UUID, BackfillResultEntity> resultByItem = results.findByItemIdIn(ids(all))
			.stream()
			.collect(Collectors.toMap(BackfillResultEntity::getItemId, Function.identity()));
		Map<UUID, List<BackfillSuggestionEntity>> suggestionsByItem = suggestions.findByItemIdInOrderByAttributeCode(ids(all))
			.stream()
			.collect(Collectors.groupingBy(BackfillSuggestionEntity::getItemId));
		return new BackfillResults(all.stream()
			.map(item -> toApi(item, resultByItem.get(item.getId()), suggestionsByItem.getOrDefault(item.getId(), List.of())))
			.toList());
	}

	/** A decision is final, because the value may have been saved to the product already. */
	@Transactional
	public BackfillSuggestion decide(UUID suggestionId, SuggestionStatus decision) {
		BackfillSuggestionEntity suggestion = suggestions.findWithLockById(suggestionId)
			.orElseThrow(() -> new ApiException(ProblemType.NOT_FOUND, null));
		if (suggestion.getStatus() == SuggestionStatus.PENDING) {
			suggestion.decide(decision, clock.instant());
		}
		else if (suggestion.getStatus() != decision) {
			throw new ApiException(ProblemType.ALREADY_DECIDED, null);
		}
		return toApi(suggestion);
	}

	private static List<UUID> ids(List<BackfillItemEntity> items) {
		return items.stream().map(BackfillItemEntity::getId).toList();
	}

	private BackfillItemResult toApi(BackfillItemEntity item, BackfillResultEntity result,
			List<BackfillSuggestionEntity> found) {
		var outcome = result == null ? BackfillItemResult.OutcomeEnum.WAITING
				: BackfillItemResult.OutcomeEnum.fromValue(DbEnum.text(result.getOutcome()));
		List<RejectedSuggestion> rejected = result == null ? List.of() : result.getRejected()
			.stream()
			.map(answer -> new RejectedSuggestion(answer.attributeCode(), answer.reason()))
			.toList();
		return new BackfillItemResult(item.getProductId(), item.getProductType(), item.getLabelText(), outcome,
				found.stream().map(this::toApi).toList(), rejected)
			.model(result == null ? null : result.getModel());
	}

	private BackfillSuggestion toApi(BackfillSuggestionEntity suggestion) {
		return new BackfillSuggestion(suggestion.getId(), suggestion.getAttributeCode(),
				BackfillSuggestion.LevelEnum.fromValue(suggestion.getLevel()), json.readTree(suggestion.getValue()),
				suggestion.getQuote(), BackfillSuggestion.StatusEnum.fromValue(DbEnum.text(suggestion.getStatus())))
			.decidedAt(suggestion.getDecidedAt() == null ? null : suggestion.getDecidedAt().atOffset(ZoneOffset.UTC));
	}

}
