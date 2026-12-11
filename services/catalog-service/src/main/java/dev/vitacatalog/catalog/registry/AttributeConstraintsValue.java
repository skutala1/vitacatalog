package dev.vitacatalog.catalog.registry;

import java.math.BigDecimal;

/**
 * The {@code constraints} JSONB of an attribute definition. All parts optional.
 * {@code min}/{@code max} apply to numbers, {@code maxLength}/{@code pattern} to text and list items.
 */
public record AttributeConstraintsValue(BigDecimal min, BigDecimal max, Integer maxLength, String pattern) {

	/** Not named isEmpty: Jackson would store it in the JSONB as an "empty" property. */
	public boolean noLimits() {
		return min == null && max == null && maxLength == null && pattern == null;
	}

}
