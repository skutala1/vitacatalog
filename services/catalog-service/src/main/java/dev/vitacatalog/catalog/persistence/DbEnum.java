package dev.vitacatalog.catalog.persistence;

import java.util.Arrays;

import jakarta.persistence.AttributeConverter;

/**
 * An enum stored as the lowercase text value used by the schema's CHECK constraints
 * (V1 uses text + CHECK rather than PostgreSQL enum types).
 */
public interface DbEnum {

	String dbValue();

	/** Base for one {@code @Converter(autoApply = true)} per enum. */
	abstract class Converter<E extends Enum<E> & DbEnum> implements AttributeConverter<E, String> {

		private final Class<E> type;

		protected Converter(Class<E> type) {
			this.type = type;
		}

		@Override
		public String convertToDatabaseColumn(E value) {
			return value == null ? null : value.dbValue();
		}

		@Override
		public E convertToEntityAttribute(String value) {
			if (value == null) {
				return null;
			}
			return Arrays.stream(type.getEnumConstants())
				.filter(e -> e.dbValue().equals(value))
				.findFirst()
				.orElseThrow(() -> new IllegalStateException("Unknown " + type.getSimpleName() + " in database"));
		}

	}

}
