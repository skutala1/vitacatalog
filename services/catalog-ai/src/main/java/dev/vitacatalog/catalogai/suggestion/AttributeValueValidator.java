package dev.vitacatalog.catalogai.suggestion;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import dev.vitacatalog.catalogai.catalog.client.model.AttributeConstraints;
import dev.vitacatalog.catalogai.catalog.client.model.AttributeDefinition;

import tools.jackson.databind.JsonNode;

/**
 * Checks one attribute value against its definition's data type, allowed values and constraints
 * (docs/catalog-domain-model.md, validation rule 2). Returns a machine-readable reason, never the value.
 * catalog-service has the same rules and the last word; this copy keeps useless suggestions from the reviewer.
 * <p>
 * Patterns are admin-supplied, so matching runs with a time limit to stop catastrophic backtracking.
 */
@Component
class AttributeValueValidator {

	static final String TYPE_MISMATCH = "type-mismatch";

	static final String NOT_ALLOWED_VALUE = "not-allowed-value";

	static final String OUT_OF_RANGE = "out-of-range";

	static final String TOO_LONG = "too-long";

	static final String PATTERN_MISMATCH = "pattern-mismatch";

	static final String PATTERN_TIMEOUT = "pattern-timeout";

	static final Duration PATTERN_TIME_LIMIT = Duration.ofMillis(50);

	/** Returns the first failed rule's reason code, or empty if the value is valid. */
	Optional<String> check(JsonNode value, AttributeDefinition definition) {
		// The generated model can have an empty list where the registry has none.
		List<String> allowedValues = definition.getAllowedValues() == null || definition.getAllowedValues().isEmpty() ? null
				: List.copyOf(definition.getAllowedValues());
		AttributeConstraints c = definition.getConstraints() == null ? new AttributeConstraints() : definition.getConstraints();
		return Optional.ofNullable(switch (definition.getDataType()) {
			case STRING -> value.isString() ? checkText(value.asString(), c) : TYPE_MISMATCH;
			case INTEGER -> value.isIntegralNumber() ? checkRange(value.decimalValue(), c) : TYPE_MISMATCH;
			case DECIMAL -> value.isNumber() ? checkRange(value.decimalValue(), c) : TYPE_MISMATCH;
			case BOOLEAN -> value.isBoolean() ? null : TYPE_MISMATCH;
			case ENUM -> !value.isString() ? TYPE_MISMATCH
					: allowedValues != null && allowedValues.contains(value.asString()) ? null : NOT_ALLOWED_VALUE;
			case STRING_LIST -> checkList(value, allowedValues, c);
		});
	}

	private String checkList(JsonNode value, List<String> allowedValues, AttributeConstraints c) {
		if (!value.isArray()) {
			return TYPE_MISMATCH;
		}
		for (JsonNode item : value) {
			if (!item.isString()) {
				return TYPE_MISMATCH;
			}
			if (allowedValues != null && !allowedValues.contains(item.asString())) {
				return NOT_ALLOWED_VALUE;
			}
			String problem = checkText(item.asString(), c);
			if (problem != null) {
				return problem;
			}
		}
		return null;
	}

	private String checkRange(BigDecimal number, AttributeConstraints c) {
		if ((c.getMin() != null && number.compareTo(c.getMin()) < 0) || (c.getMax() != null && number.compareTo(c.getMax()) > 0)) {
			return OUT_OF_RANGE;
		}
		return null;
	}

	private String checkText(String text, AttributeConstraints c) {
		if (c.getMaxLength() != null && text.codePointCount(0, text.length()) > c.getMaxLength()) {
			return TOO_LONG;
		}
		if (c.getPattern() != null) {
			try {
				if (!Pattern.compile(c.getPattern()).matcher(new DeadlineCharSequence(text, deadline())).matches()) {
					return PATTERN_MISMATCH;
				}
			}
			catch (PatternTimeoutException ex) {
				return PATTERN_TIMEOUT;
			}
		}
		return null;
	}

	private static long deadline() {
		return System.nanoTime() + PATTERN_TIME_LIMIT.toNanos();
	}

	/** Aborts a regex match once the deadline passes: the matcher reads every character through charAt. */
	private record DeadlineCharSequence(CharSequence inner, long deadlineNanos) implements CharSequence {

		@Override
		public char charAt(int index) {
			if (System.nanoTime() > deadlineNanos) {
				throw new PatternTimeoutException();
			}
			return inner.charAt(index);
		}

		@Override
		public int length() {
			return inner.length();
		}

		@Override
		public CharSequence subSequence(int start, int end) {
			return new DeadlineCharSequence(inner.subSequence(start, end), deadlineNanos);
		}

		@Override
		public String toString() {
			return inner.toString();
		}

	}

	private static final class PatternTimeoutException extends RuntimeException {

		PatternTimeoutException() {
			super(null, null, false, false);
		}

	}

}
