package dev.vitacatalog.catalogai.claude;

import java.util.List;

/**
 * Claude's answer to a product question, checked for markers and citations.
 *
 * @param text only the text that Claude cited; empty unless the outcome is {@code ANSWERED}
 * @param citations empty unless the outcome is {@code ANSWERED}
 */
public record QuestionAnswer(Outcome outcome, String text, List<Citation> citations) {

	public enum Outcome {
		ANSWERED, NOT_IN_SOURCES, ASK_A_PROFESSIONAL, OFF_TOPIC
	}

	/** @param source the index of the cited product in the list that was sent */
	public record Citation(int source, String quote) {
	}

	static QuestionAnswer refusal(Outcome outcome) {
		return new QuestionAnswer(outcome, "", List.of());
	}

}
