package dev.vitacatalog.catalogai.claude;

import java.util.List;
import java.util.stream.Collectors;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral;
import com.anthropic.models.beta.messages.BetaJsonOutputFormat;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlockParam;
import com.anthropic.models.beta.messages.MessageCreateParams;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

import tools.jackson.databind.json.JsonMapper;

/** Asks Claude which of the given attributes a label states. The answer has the right shape, but isn't checked yet. */
@Component
public class LabelReader {

	private static final Logger log = LoggerFactory.getLogger(LabelReader.class);

	private final AnthropicClient claude;

	private final ClaudeSettings settings;

	private final JsonMapper json;

	LabelReader(AnthropicClient claude, ClaudeSettings settings, JsonMapper json) {
		this.claude = claude;
		this.settings = settings;
		this.json = json;
	}

	public LabelAnswer read(String labelText, List<AttributeDefinition> attributes) {
		BetaMessage message = ask(MessageCreateParams.builder()
			.model(settings.model())
			.maxTokens(settings.maxTokens())
			// The instructions and attributes are the same for every label of a product type: a cached prefix. A request
			// within 5 minutes of the last one reads it for a fraction of the price. Below 512 tokens nothing is cached.
			.systemOfBetaTextBlockParams(List.of(BetaTextBlockParam.builder()
				.text(LabelPrompt.system(attributes, json))
				.cacheControl(BetaCacheControlEphemeral.builder().build())
				.build()))
			.addUserMessage(LabelPrompt.user(labelText))
			.outputConfig(BetaOutputConfig.builder()
				.effort(BetaOutputConfig.Effort.of(settings.effort()))
				.format(BetaJsonOutputFormat.builder().schema(schema(attributes)).build())
				.build())
			// Safety classifiers can decline harmless supplement text. Another model then gets a try (ADR 0010).
			.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
			.fallbacksDefault()
			.build());

		try {
			return answer(message);
		}
		catch (AnthropicException ex) {
			// The SDK checks fields when they are read. Its message can quote the answer, so it isn't logged.
			throw unusable();
		}
	}

	private LabelAnswer answer(BetaMessage message) {
		BetaStopReason stopReason = message.stopReason().orElse(null);
		var usage = message.usage();
		log.info("Claude answered: model={} stopReason={} inputTokens={} cacheWriteTokens={} cacheReadTokens={} "
				+ "outputTokens={}", message.model().asString(), stopReason, usage.inputTokens(),
				usage.cacheCreationInputTokens().orElse(0L), usage.cacheReadInputTokens().orElse(0L), usage.outputTokens());
		if (BetaStopReason.REFUSAL.equals(stopReason)) {
			throw new ApiException(ProblemType.AI_REFUSED, null);
		}
		if (!BetaStopReason.END_TURN.equals(stopReason)) {
			// Most likely max_tokens: the JSON is cut off.
			throw new ApiException(ProblemType.AI_ANSWER_UNUSABLE, null);
		}
		return new LabelAnswer(message.model().asString(), parse(message));
	}

	private BetaMessage ask(MessageCreateParams request) {
		try {
			return claude.beta().messages().create(request);
		}
		// Only the status, type and request id are logged: the API's messages can quote the request.
		catch (AnthropicServiceException ex) {
			log.error("Claude API error: status={} type={} requestId={}", ex.statusCode(),
					ex.type().map(Object::toString).orElse("none"), ex.requestId().orElse("none"));
			throw new ApiException(ProblemType.AI_UNAVAILABLE, null);
		}
		catch (AnthropicException ex) {
			log.error("The Claude API can't be called: {}", ex.getClass().getName());
			throw new ApiException(ProblemType.AI_UNAVAILABLE, null);
		}
	}

	private List<LabelAnswer.Finding> parse(BetaMessage message) {
		String text = message.content().stream()
			.flatMap(block -> block.text().stream())
			.map(block -> block.text())
			.collect(Collectors.joining());
		return Findings.parse(text, json).orElseThrow(LabelReader::unusable);
	}

	private static ApiException unusable() {
		log.error("Claude's answer doesn't match the schema");
		return new ApiException(ProblemType.AI_ANSWER_UNUSABLE, null);
	}

	private static BetaJsonOutputFormat.Schema schema(List<AttributeDefinition> attributes) {
		var schema = BetaJsonOutputFormat.Schema.builder();
		LabelPrompt.schema(attributes).forEach((key, value) -> schema.putAdditionalProperty(key, JsonValue.from(value)));
		return schema.build();
	}

}
