package dev.vitacatalog.legacy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

/** Pins what the public pages and the JSON do today, including where they disagree. Quirk numbers: README.md. */
class StorefrontQuirksTests extends LegacyTestSupport {

	@Test
	void homeRedirectsToTheList() {
		assertThat(get("/")).hasStatus(HttpStatus.FOUND).hasRedirectedUrl("/products");
	}

	@ParameterizedTest(name = "quirk 1: product {0} in {1}: page {2}, JSON {4} {3}")
	@CsvSource({
			"1, US, USD 8.00, 8.00, USD", // a real sale: both agree
			"4, US, USD 12.00, 14.00, USD", // "sale" price above the normal price
			"12, US, USD 16.00, 0.00, USD", // sale price of zero
			"2, CA, CAD 24.98, 18.50, CAD", // no Canadian price: 18.50 * 1.35 on the page
			"3, UK, Not sold in your region, 10.50, GBP", // no UK price
			"1, UK, GBP 8.99, 8.99, GBP" })
	void pageAndJsonDisagreeOnPrices(int id, String region, String pagePrice, String jsonPrice, String currency) {
		assertThat(body(get("/products/{id}?region={region}", id, region)))
			.contains("<p class=\"price\">" + pagePrice + "</p>");
		var json = get("/api/products/{id}?region={region}", id, region);
		assertThat(json).bodyJson().extractingPath("$.price").isEqualTo(jsonPrice);
		assertThat(json).bodyJson().extractingPath("$.currency").isEqualTo(currency);
	}

	@ParameterizedTest(name = "quirk 2: product {0}: page \"{1}\", JSON in_stock {2}, listed {3}")
	@CsvSource({
			"1, In stock, Y, true",
			"3, Only 3 left, Y, true",
			"5, Out of stock, Y, true", // products.stock 12, warehouses 0
			"6, In stock, N, false", // products.stock 0, warehouses 8
			"12, Out of stock, Y, true" }) // no warehouse row
	void stockHasTwoSources(int id, String availability, String inStock, boolean listed) {
		assertThat(body(get("/products/{id}", id))).contains("<p class=\"availability\">" + availability + "</p>");
		assertThat(get("/api/products/{id}", id)).bodyJson().extractingPath("$.in_stock").isEqualTo(inStock);
		String list = body(get("/products")) + body(get("/products?page=2"));
		assertThat(list.contains("/products/" + id + "?")).isEqualTo(listed);
	}

	@Test
	void quirk1RegionsIgnoreCaseOnThePageOnly() {
		assertThat(body(get("/products/1?region=ca"))).contains("CAD 13.99");
		assertThat(get("/api/products/1?region=ca")).bodyJson().extractingPath("$.currency").isEqualTo("USD");
		assertThat(body(get("/products/1?region=elsewhere"))).contains("USD 8.00");
		assertThat(get("/api/products/1?region=elsewhere")).bodyJson().extractingPath("$.currency").isEqualTo("USD");
	}

	@Test
	void quirk2JsonListsProductsWithoutStock() {
		assertThat(get("/api/products")).bodyJson().extractingPath("$[*].id").asArray()
			.containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 12);
	}

	@Test
	void quirk3DiscontinuedProductsKeepTheirPageButNotTheirJson() {
		assertThat(get("/products/10")).hasStatusOk().bodyText().contains("No longer available");
		assertThat(get("/api/products/10")).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void pendingProductsAreNotPublic() {
		assertThat(get("/products/11")).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get("/api/products/11")).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(body(get("/products?q=gummies"))).contains("No products found.");
		assertThat(get("/api/products?q=Multi")).bodyJson().isStrictlyEqualTo("[]");
	}

	@Test
	void quirk4PageSearchesEverywhereAndJsonOnlyTheStartOfTheName() {
		assertThat(body(get("/products?q=testerra"))).contains("Vitamin C Tablets", "Magnesium Capsules");
		assertThat(get("/api/products?q=testerra")).bodyJson().isStrictlyEqualTo("[]");
		assertThat(get("/api/products?q=whey")).bodyJson().extractingPath("$[*].id").asArray().containsExactly(7, 8, 9);
	}

	@Test
	void quirk4SearchTextCanHoldWildcards() {
		assertThat(get("/api/products?q={q}", "%iron")).bodyJson().extractingPath("$[*].id").asArray()
			.containsExactly(12);
		assertThat(body(get("/products?q={q}", "D_3"))).contains("Vitamin D-3 Soft Gels")
			.doesNotContain("Vitamin D3 Softgels");
	}

	@Test
	void quirk5CategoryFilterMissesOtherSpellings() {
		assertThat(body(get("/products?category=vitamins")))
			.contains("Vitamin D3 Softgels", "Vitamin D3 Softgels 120", "Vitamin C Tablets")
			.doesNotContain("Vitamin D-3 Soft Gels"); // category "Vitamin"
	}

	@Test
	void quirk6OtherSizesIncludeOtherFlavorsAndMissUnlinkedDuplicates() {
		assertThat(body(get("/products/7"))).contains("Whey Protein Chocolate (1000g)",
				"Whey Protein Vanilla LARGE (5 lbs)");
		assertThat(body(get("/products/1"))).contains("Vitamin D3 Softgels 120 (120 count)")
			.doesNotContain("Vitamin D-3 Soft Gels");
	}

	@Test
	void quirk7PriceSortIgnoresSalePrices() {
		// The sale price of product 7 (30.00) is shown, but it is sorted by 35.00. Product 12 costs 16.00.
		String list = body(get("/products?sort=price"));
		assertThat(list).containsSubsequence("Vitamin D3 Softgels", "Vitamin D-3 Soft Gels", "Vitamin C Tablets",
				"Magnesium Capsules", "Liquid Iron", "Vitamin D3 Softgels 120", "Whey Protein Vanilla", "USD 30.00",
				"Whey Protein Chocolate", "USD 35.00");
		jdbc.update("UPDATE products SET sale_price_us = 1 WHERE id = 9");
		assertThat(body(get("/products?sort=price"))).containsSubsequence("USD 8.00", "USD 35.00", "USD 1.00");
	}

	@Test
	void listHasPagesOfTenAndJsonHasNone() {
		for (int i = 0; i < 5; i++) {
			jdbc.update("INSERT INTO products (sku, name, status, price_us, stock) VALUES (?, ?, 'A', 5, 1)", "Z-" + i,
					"Zz Filler " + i);
		}
		// The seed has 10 active products, 9 of them with stock: page 1 has room for one more.
		assertThat(body(get("/products"))).contains("Zz Filler 0", ">Next</a>")
			.doesNotContain("Zz Filler 1", ">Previous</a>");
		assertThat(body(get("/products?page=2"))).contains("Zz Filler 1", "Zz Filler 4", ">Previous</a>")
			.doesNotContain("Zz Filler 0", ">Next</a>");
		assertThat(get("/api/products")).bodyJson().extractingPath("$.length()").isEqualTo(15);
	}

	@Test
	void quirk12JsonListStopsAt100() {
		jdbc.update("INSERT INTO products (sku, name, status, price_us) "
				+ "SELECT 'Z-' || n, 'Filler', 'A', 5 FROM generate_series(1, 120) n");
		assertThat(get("/api/products")).bodyJson().extractingPath("$.length()").isEqualTo(100);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1", "abc", "99999999999" })
	void quirk12InvalidPageNumbersMeanPageOne(String page) {
		assertThat(get("/products?page={page}", page)).hasStatusOk().bodyText().contains("Liquid Iron");
	}

	@Test
	void jsonKeepsItsOddFieldNamesAndRawValues() {
		assertThat(get("/api/products/8")).hasStatusOk().bodyJson().isStrictlyEqualTo("""
				{"id":8,"SKU":"EX-WP-C-1","name":"Whey Protein Chocolate","brand":"Examplia",
				 "category":"Protein Powder","form":"powder","size":"1000g","tags":"GF","price":"35.00",
				 "currency":"USD","in_stock":"Y","description":"Chocolate protein powder.",
				 "extra":"flavour=choc;source=Whey"}""");
	}

	@Test
	void quirk14MissingTagsAreEmptyButOtherMissingValuesAreNull() {
		jdbc.update("UPDATE products SET tags = NULL WHERE id = 12");
		var json = get("/api/products/12");
		assertThat(json).bodyJson().extractingPath("$.tags").isEqualTo("");
		for (String field : new String[] { "brand", "category", "description", "extra" }) {
			assertThat(json).bodyJson().extractingPath("$." + field).isNull();
		}
	}

	@Test
	void unknownProductsAre404() {
		assertThat(get("/products/999")).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get("/api/products/999")).hasStatus(HttpStatus.NOT_FOUND);
	}

}
