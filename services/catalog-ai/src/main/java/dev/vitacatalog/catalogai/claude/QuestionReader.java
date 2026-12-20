package dev.vitacatalog.catalogai.claude;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import com.anthropic.client.AnthropicClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.MessageCreateParams;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import dev.vitacatalog.catalogai.claude.QuestionAnswer.Citation;
import dev.vitacatalog.catalogai.claude.QuestionAnswer.Outcome;
import dev.vitacatalog.catalogai.search.client.model.Product;
import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/**
 * Asks Claude a shopper's question about the given products, with citations (ADR 0017). Structured outputs can't be
 * used together with citations, so the markers and citations are checked here. Never logs the question or the answer.
 */
@Component
public class QuestionReader {

	private static final Logger log = LoggerFactory.getLogger(QuestionReader.class);

	private final AnthropicClient claude;

	private final ClaudeSettings claudeSettings;

	private final QuestionSettings settings;

	QuestionReader(AnthropicClient claude, ClaudeSettings claudeSettings, QuestionSettings settings) {
		this.claude = claude;
		this.claudeSettings = claudeSettings;
		this.settings = settings;
	}

	/** @param products the asked-about product first */
	public QuestionAnswer answer(List<Product> products, String question) {
		BetaMessage message = ClaudeCalls.create(claude, MessageCreateParams.builder()
			.model(claudeSettings.model())
			.maxTokens(settings.maxTokens())
			.system(QuestionPrompt.system())
			.addUserMessageOfContentBlockParams(QuestionPrompt.user(products, question))
			.outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.of(settings.effort())).build())
			// As for labels (ADR 0010): if a safety classifier declines, another model gets a try.
			.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
			.fallbacksDefault()
			.build());
		try {
			QuestionAnswer answer = check(message, products.size());
			var usage = message.usage();
			log.info("Claude answered a question: model={} stopReason={} outcome={} citations={} inputTokens={} "
					+ "outputTokens={}", message.model().asString(), message.stopReason().orElse(null), answer.outcome(),
					answer.citations().size(), usage.inputTokens(), usage.outputTokens());
			return answer;
		}
		catch (AnthropicException ex) {
			// The SDK checks fields when they are read. Its message can quote the answer, so it isn't logged.
			log.error("Claude's answer to a question can't be read");
			throw new ApiException(ProblemType.AI_ANSWER_UNUSABLE, null);
		}
	}

	private static QuestionAnswer check(BetaMessage message, int sources) {
		BetaStopReason stopReason = message.stopReason().orElse(null);
		// A refusal by the safety classifiers is treated as having no answer (ADR 0017).
		if (BetaStopReason.REFUSAL.equals(stopReason)) {
			return QuestionAnswer.refusal(Outcome.NOT_IN_SOURCES);
		}
		if (!BetaStopReason.END_TURN.equals(stopReason)) {
			// Most likely max_tokens: the answer is cut off.
			log.error("Claude's answer to a question is incomplete: stopReason={}", stopReason);
			throw new ApiException(ProblemType.AI_ANSWER_UNUSABLE, null);
		}
		List<BetaTextBlock> blocks = message.content()
			.stream()
			.flatMap(block -> block.text().stream())
			.toList();
		String all = blocks.stream().map(BetaTextBlock::text).collect(Collectors.joining());
		// A marker wins over any text around it. The strictest one wins over the others.
		if (all.contains(QuestionPrompt.ASK_A_PROFESSIONAL)) {
			return QuestionAnswer.refusal(Outcome.ASK_A_PROFESSIONAL);
		}
		if (all.contains(QuestionPrompt.OFF_TOPIC)) {
			return QuestionAnswer.refusal(Outcome.OFF_TOPIC);
		}
		if (all.contains(QuestionPrompt.NOT_IN_SOURCES)) {
			return QuestionAnswer.refusal(Outcome.NOT_IN_SOURCES);
		}
		// Only cited text reaches the shopper: anything Claude added on its own is dropped.
		List<String> texts = new ArrayList<>();
		List<Citation> citations = new ArrayList<>();
		for (BetaTextBlock block : blocks) {
			List<Citation> found = citations(block, sources);
			if (!found.isEmpty() && !block.text().isBlank()) {
				texts.add(block.text().strip());
				found.stream().filter(citation -> !citations.contains(citation)).forEach(citations::add);
			}
		}
		if (texts.isEmpty()) {
			return QuestionAnswer.refusal(Outcome.NOT_IN_SOURCES);
		}
		return new QuestionAnswer(Outcome.ANSWERED, String.join(" ", texts).replaceAll("\\s+", " "), citations);
	}

	/** Citations of the products that were sent. Anything else doesn't count. */
	private static List<Citation> citations(BetaTextBlock block, int sources) {
		return block.citations()
			.orElse(List.of())
			.stream()
			.flatMap(citation -> citation.searchResultLocation().stream())
			.filter(location -> location.searchResultIndex() >= 0 && location.searchResultIndex() < sources)
			.map(location -> new Citation((int) location.searchResultIndex(), location.citedText().strip()))
			.toList();
	}

}
