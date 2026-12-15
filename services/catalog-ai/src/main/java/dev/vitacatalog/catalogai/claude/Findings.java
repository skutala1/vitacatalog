package dev.vitacatalog.catalogai.claude;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** The JSON that {@link LabelPrompt#schema} asks for. */
record Findings(List<LabelAnswer.Finding> findings) {

	/** As in catalog-service. The schema lists the allowed codes; this keeps any other text out of our responses. */
	private static final Pattern CODE = Pattern.compile("[a-z][a-z0-9_]{0,59}");

	/** Empty if the text isn't a complete answer. Why isn't logged: the parser's message can quote the answer. */
	static Optional<List<LabelAnswer.Finding>> parse(String text, JsonMapper json) {
		Findings answer;
		try {
			answer = json.readValue(text, Findings.class);
		}
		catch (JacksonException ex) {
			return Optional.empty();
		}
		return answer != null && answer.findings() != null && answer.findings().stream().allMatch(Findings::isComplete)
				? Optional.of(answer.findings()) : Optional.empty();
	}

	private static boolean isComplete(LabelAnswer.Finding finding) {
		return finding != null && finding.attributeCode() != null
				&& CODE.matcher(finding.attributeCode()).matches() && finding.value() != null && finding.quote() != null;
	}

}
