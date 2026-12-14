package dev.vitacatalog.catalogai.claude;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.batches.BatchCreateParams;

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

	private final ClaudeSettings settings;

	private final JsonMapper json;

	LabelBatches(AnthropicClient claude, ClaudeSettings settings, JsonMapper json) {
		// Never repeated automatically: after a lost answer the batch may exist, and a second one costs the same again.
		this.claude = claude.withOptions(options -> options.maxRetries(0));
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
			String id = claude.messages().batches().create(batch.build()).id();
			log.info("Claude accepted a batch: batchId={} labels={}", id, labels.size());
			return id;
		}
		// Only the status, type and request id are logged: the API's messages can quote the request.
		catch (AnthropicServiceException ex) {
			log.error("Claude API error: status={} type={} requestId={}", ex.statusCode(),
					ex.type().map(Object::toString).orElse("none"), ex.requestId().orElse("none"));
			throw new BatchNotCreatedException(REFUSALS.contains(ex.statusCode()));
		}
		catch (AnthropicException ex) {
			log.error("The Claude API can't be called, or its answer can't be read: {}", ex.getClass().getName());
			throw new BatchNotCreatedException(false);
		}
	}

	/** Like {@link LabelReader}'s request, but batches don't support fallback models. */
	private BatchCreateParams.Request.Params request(String labelText, List<AttributeDefinition> attributes) {
		var schema = JsonOutputFormat.Schema.builder();
		LabelPrompt.schema(attributes).forEach((key, value) -> schema.putAdditionalProperty(key, JsonValue.from(value)));
		return BatchCreateParams.Request.Params.builder()
			.model(settings.model())
			.maxTokens(settings.maxTokens())
			.system(LabelPrompt.system(attributes, json))
			.addUserMessage(LabelPrompt.user(labelText))
			.outputConfig(OutputConfig.builder()
				.effort(OutputConfig.Effort.of(settings.effort()))
				.format(JsonOutputFormat.builder().schema(schema.build()).build())
				.build())
			.build();
	}

}
