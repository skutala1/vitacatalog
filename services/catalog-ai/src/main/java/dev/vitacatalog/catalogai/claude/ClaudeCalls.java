package dev.vitacatalog.catalogai.claude;

import com.anthropic.client.AnthropicClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.MessageCreateParams;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.vitacatalog.catalogai.web.ApiException;
import dev.vitacatalog.catalogai.web.ProblemType;

/** One call to the Messages API, for labels and questions alike. Logs nothing that was sent or answered. */
final class ClaudeCalls {

	private static final Logger log = LoggerFactory.getLogger(ClaudeCalls.class);

	private ClaudeCalls() {
	}

	static BetaMessage create(AnthropicClient claude, MessageCreateParams request) {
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

}
