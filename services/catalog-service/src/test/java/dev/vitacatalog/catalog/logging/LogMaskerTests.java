package dev.vitacatalog.catalog.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.vitacatalog.catalog.TestTokens;

/** All values are synthetic: example.com addresses and fictional 555-01xx phone numbers. */
class LogMaskerTests {

	@Test
	void masksPostgresKeyDetailsButKeepsTheColumn() {
		assertThat(LogMasker.mask("Detail: Key (slug)=(synthetic-secret-slug) already exists."))
			.isEqualTo("Detail: Key (slug)=([masked]) already exists.");
		assertThat(LogMasker.mask("Detail: Key (product_type_code)=(no-such) is not present in table \"product_type\"."))
			.isEqualTo("Detail: Key (product_type_code)=([masked]) is not present in table \"product_type\".");
	}

	@Test
	void valuesContainingParenthesesDontEndTheMatchEarly() {
		assertThat(LogMasker.mask("Key (name)=(Synthetic (Secret) Name) already exists."))
			.isEqualTo("Key (name)=([masked]) already exists.");
	}

	@Test
	void masksFailingRowDetails() {
		assertThat(LogMasker.mask("Detail: Failing row contains (0193b2c4-1a2b-7c3d-8e9f-0a1b2c3d4e5f, Synthetic Name, x)."))
			.isEqualTo("Detail: Failing row contains ([masked]).");
	}

	@Test
	void masksJsonDocumentsQuotedByPostgres() {
		assertThat(LogMasker.mask("ERROR: unsupported Unicode escape sequence\n  Where: JSON data, line 1: {\"origin\":\"secret...\nnext line"))
			.isEqualTo("ERROR: unsupported Unicode escape sequence\n  Where: JSON data, line 1: [masked]\nnext line");
	}

	@Test
	void masksAccessTokens() {
		assertThat(LogMasker.mask("Authorization: Bearer " + TestTokens.all() + ", retrying"))
			.isEqualTo("Authorization: Bearer [token], retrying");
	}

	@ParameterizedTest
	@ValueSource(ints = { 0x2028, 0x2029, 0x85 })
	void unicodeLineSeparatorsDontEndTheMatch(int separator) {
		String value = "a" + Character.toString(separator) + "secret";

		assertThat(LogMasker.mask("JSON data, line 1: {\"origin\":\"" + value + "...")).doesNotContain("secret");
		assertThat(LogMasker.mask("Key (name)=(" + value + ") already exists.")).doesNotContain("secret");
		assertThat(LogMasker.mask("Key (name)=(" + value + ") is odd.")).doesNotContain("secret");
		assertThat(LogMasker.mask("Failing row contains (1, " + value + ").")).doesNotContain("secret");
	}

	@Test
	void masksEmailAddresses() {
		assertThat(LogMasker.mask("contact jane.doe+test@mail.example.com now")).isEqualTo("contact [email] now");
	}

	@ParameterizedTest
	@ValueSource(strings = { "202-555-0143", "(202) 555-0143", "+1 202 555 0143", "202.555.0143", "+4930555010199" })
	void masksPhoneNumbers(String phone) {
		assertThat(LogMasker.mask("call " + phone + " today")).isEqualTo("call [phone] today");
	}

	@ParameterizedTest
	@ValueSource(strings = { "0193b2c4-1a2b-7c3d-8e9f-0a1b2c3d4e5f", "2026-12-11T15:57:35.123Z", "VC-000123-120",
			"potency_per_serving", "version 3 of 12", "took 1234567 ns", "Spring Boot 4.2.0", "/api/v1/products" })
	void leavesNonPersonalDataAlone(String text) {
		assertThat(LogMasker.mask(text)).isEqualTo(text);
	}

	@Test
	void maskingIsIdempotent() {
		String once = LogMasker.mask("Key (slug)=(a) already exists; mail a@example.com; phone 202-555-0143");
		assertThat(LogMasker.mask(once)).isEqualTo(once);
	}

	@Test
	void handlesNullAndEmpty() {
		assertThat(LogMasker.mask(null)).isNull();
		assertThat(LogMasker.mask("")).isEmpty();
	}

}
