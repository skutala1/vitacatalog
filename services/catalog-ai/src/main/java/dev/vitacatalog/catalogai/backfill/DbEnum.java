package dev.vitacatalog.catalogai.backfill;

import java.util.Locale;

import jakarta.persistence.AttributeConverter;

/** Stores an enum constant as the text that the API uses too: {@code SUBMISSION_REFUSED} as {@code submission-refused}. */
abstract class DbEnum<E extends Enum<E>> implements AttributeConverter<E, String> {

	private final Class<E> type;

	DbEnum(Class<E> type) {
		this.type = type;
	}

	static String text(Enum<?> constant) {
		return constant.name().toLowerCase(Locale.ROOT).replace('_', '-');
	}

	@Override
	public String convertToDatabaseColumn(E constant) {
		return constant == null ? null : text(constant);
	}

	@Override
	public E convertToEntityAttribute(String text) {
		return text == null ? null : Enum.valueOf(type, text.toUpperCase(Locale.ROOT).replace('-', '_'));
	}

}
