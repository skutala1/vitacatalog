package dev.vitacatalog.catalogai.claude;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.batches.BatchCreateParams;
import com.anthropic.models.messages.batches.MessageBatch;
import com.anthropic.models.messages.batches.MessageBatchIndividualResponse;
import com.anthropic.models.messages.batches.MessageBatchResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;

import tools.jackson.databind.json.JsonMapper;

/** Sends many labels to Claude as one batch, at half the normal price (ADR 0012). */
@Component
public class LabelBatches {

	private static final Logger log = LoggerFactory.getLogger(LabelBatches.class);

	private final AnthropicClient claude;

	private final AnthropicClient claudeWithoutRetries;

	private final ClaudeSettings settings;

	private final JsonMapper json;

	LabelBatches(AnthropicClient claude, ClaudeSettings settings, JsonMapper json) {
		this.claude = claude;
		// For creating batches: after a lost answer the batch may exist, and a second one costs the same again.
		this.claudeWithoutRetries = claude.withOptions(options -> options.maxRetries(0));
		this.settings = settings;
		this.json = json;
	}

	/** With these the API says for sure that it didn't create a batch. Others, such as a timeout (408), don't. */
	private static final Set<Integer> REFUSALS = Set.of(400, 401, 402, 403, 404, 413, 422, 429);

	public record Label(String id, String text, String productType) {
	}

	/**
	 * @param attributesByType the attributes to look for, for every product type among the labels
	 * @return Anthropic's id of the batch
	 * @throws BatchNotCreatedException if there is no batch, or if that isn't known
	 */
	public String submit(List<Label> labels, Map<String, List<AttributeDefinition>> attributesByType) {
		var batch = BatchCreateParams.builder();
		for (Label label : labels) {
			batch.addRequest(BatchCreateParams.Request.builder()
				.customId(label.id())
				.params(request(label.text(), attributesByType.get(label.productType())))
				.build());
		}
		try {
			String id = claudeWithoutRetries.messages().batches().create(batch.build()).id();
			log.info("Claude accepted a batch: batchId={} labels={}", id, labels.size());
			return id;
		}
		catch (AnthropicServiceException ex) {
			logError(ex);
			throw new BatchNotCreatedException(REFUSALS.contains(ex.statusCode()));
		}
		catch (AnthropicException ex) {
			log.error("The Claude API can't be called, or its answer can't be read: {}", ex.getClass().getName());
			throw new BatchNotCreatedException(false);
		}
	}

	/**
	 * @return one answer per label, in any order; empty while the batch is being processed
	 * @throws BatchUnavailableException if the batch can't be read
	 */
	public Optional<List<BatchAnswer>> answers(String batchId) {
		try {
			var batches = claude.messages().batches();
			if (!MessageBatch.ProcessingStatus.ENDED.equals(batches.retrieve(batchId).processingStatus())) {
				return Optional.empty();
			}
			try (var results = batches.resultsStreaming(batchId)) {
				return Optional.of(results.stream().map(this::answer).toList());
			}
		}
		catch (AnthropicServiceException ex) {
			logError(ex);
			throw new BatchUnavailableException(ex.statusCode() == 404);
		}
		catch (AnthropicException ex) {
			log.error("A batch can't be read: {}", ex.getClass().getName());
			throw new BatchUnavailableException(false);
		}
	}

	private BatchAnswer answer(MessageBatchIndividualResponse response) {
		String id = response.customId();
		try {
			MessageBatchResult result = response.result();
			if (result.isSucceeded()) {
				return answer(id, result.asSucceeded().message());
			}
			return new BatchAnswer(id, result.isExpired() ? BatchAnswer.Status.EXPIRED
					: result.isCanceled() ? BatchAnswer.Status.CANCELED : BatchAnswer.Status.ERROR, null);
		}
		catch (AnthropicException ex) {
			// The SDK checks fields when they are read. Its message can quote the answer, so it isn't logged.
			return new BatchAnswer(id, BatchAnswer.Status.UNUSABLE_ANSWER, null);
		}
	}

	private BatchAnswer answer(String id, Message message) {
		StopReason stopReason = message.stopReason().orElse(null);
		var usage = message.usage();
		log.info("Claude answered in a batch: model={} stopReason={} inputTokens={} cacheWriteTokens={} "
				+ "cacheReadTokens={} outputTokens={}", message.model().asString(), stopReason, usage.inputTokens(),
				usage.cacheCreationInputTokens().orElse(0L), usage.cacheReadInputTokens().orElse(0L), usage.outputTokens());
		if (StopReason.REFUSAL.equals(stopReason)) {
			return new BatchAnswer(id, BatchAnswer.Status.DECLINED, null);
		}
		String text = message.content().stream()
			.flatMap(block -> block.text().stream())
			.map(block -> block.text())
			.collect(Collectors.joining());
		return Optional.of(text)
			.filter(complete -> StopReason.END_TURN.equals(stopReason))
			.flatMap(complete -> Findings.parse(complete, json))
			.map(findings -> new BatchAnswer(id, BatchAnswer.Status.READ,
					new LabelAnswer(message.model().asString(), findings)))
			.orElseGet(() -> new BatchAnswer(id, BatchAnswer.Status.UNUSABLE_ANSWER, null));
	}

	/** Only the status, type and request id: the API's messages can quote the request. */
	private static void logError(AnthropicServiceException ex) {
		log.error("Claude API error: status={} type={} requestId={}", ex.statusCode(),
				ex.type().map(Object::toString).orElse("none"), ex.requestId().orElse("none"));
	}

	/** Like {@link LabelReader}'s request, but batches don't support fallback models. */
	private BatchCreateParams.Request.Params request(String labelText, List<AttributeDefinition> attributes) {
		var schema = JsonOutputFormat.Schema.builder();
		LabelPrompt.schema(attributes).forEach((key, value) -> schema.putAdditionalProperty(key, JsonValue.from(value)));
		return BatchCreateParams.Request.Params.builder()
			.model(settings.model())
			.maxTokens(settings.maxTokens())
			// Labels of one product type share this prefix. A batch often takes longer than 5 minutes and runs its
			// requests in any order, so the cache lasts an hour (Anthropic's advice for batches). Hits aren't guaranteed.
			.systemOfTextBlockParams(List.of(TextBlockParam.builder()
				.text(LabelPrompt.system(attributes, json))
				.cacheControl(CacheControlEphemeral.builder().ttl(CacheControlEphemeral.Ttl.TTL_1H).build())
				.build()))
			.addUserMessage(LabelPrompt.user(labelText))
			.outputConfig(OutputConfig.builder()
				.effort(OutputConfig.Effort.of(settings.effort()))
				.format(JsonOutputFormat.builder().schema(schema.build()).build())
				.build())
			.build();
	}

}
