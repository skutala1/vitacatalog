package dev.vitacatalog.catalog.registry;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;

/**
 * Checks one attribute value against its definition's data type, allowed values and constraints
 * (docs/catalog-domain-model.md, validation rule 2). Returns a machine-readable reason, never the value.
 * <p>
 * Patterns are admin-supplied, so matching runs with a time limit to stop catastrophic backtracking.
 */
@Component
public class AttributeValueValidator {

	public static final String TYPE_MISMATCH = "type-mismatch";

	public static final String NOT_ALLOWED_VALUE = "not-allowed-value";

	public static final String OUT_OF_RANGE = "out-of-range";

	public static final String TOO_LONG = "too-long";

	public static final String PATTERN_MISMATCH = "pattern-mismatch";

	public static final String PATTERN_TIMEOUT = "pattern-timeout";

	static final Duration PATTERN_TIME_LIMIT = Duration.ofMillis(50);

	/** Returns the first failed rule's reason code, or empty if the value is valid. */
	public Optional<String> check(JsonNode value, AttributeDataType dataType, List<String> allowedValues,
			AttributeConstraintsValue constraints) {
		AttributeConstraintsValue c = constraints == null ? new AttributeConstraintsValue(null, null, null, null) : constraints;
		return Optional.ofNullable(switch (dataType) {
			case STRING -> value.isString() ? checkText(value.asString(), c) : TYPE_MISMATCH;
			case INTEGER -> value.isIntegralNumber() ? checkRange(value.decimalValue(), c) : TYPE_MISMATCH;
			case DECIMAL -> value.isNumber() ? checkRange(value.decimalValue(), c) : TYPE_MISMATCH;
			case BOOLEAN -> value.isBoolean() ? null : TYPE_MISMATCH;
			case ENUM -> !value.isString() ? TYPE_MISMATCH
					: allowedValues != null && allowedValues.contains(value.asString()) ? null : NOT_ALLOWED_VALUE;
			case STRING_LIST -> checkList(value, allowedValues, c);
		});
	}

	private String checkList(JsonNode value, List<String> allowedValues, AttributeConstraintsValue c) {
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

	private String checkRange(BigDecimal number, AttributeConstraintsValue c) {
		if ((c.min() != null && number.compareTo(c.min()) < 0) || (c.max() != null && number.compareTo(c.max()) > 0)) {
			return OUT_OF_RANGE;
		}
		return null;
	}

	private String checkText(String text, AttributeConstraintsValue c) {
		if (c.maxLength() != null && text.codePointCount(0, text.length()) > c.maxLength()) {
			return TOO_LONG;
		}
		if (c.pattern() != null) {
			try {
				if (!Pattern.compile(c.pattern()).matcher(new DeadlineCharSequence(text, deadline())).matches()) {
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
