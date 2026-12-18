package dev.vitacatalog.search;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import dev.vitacatalog.search.ProductSearch.Criteria;
import dev.vitacatalog.search.ProductSearch.Hit;
import dev.vitacatalog.search.ProductSearch.Page;
import dev.vitacatalog.search.ProductSearch.Sources;
import dev.vitacatalog.search.api.ProductsApi;
import dev.vitacatalog.search.api.model.Product;
import dev.vitacatalog.search.api.model.ProductPage;
import dev.vitacatalog.search.api.model.QuestionSources;
import dev.vitacatalog.search.api.model.Variant;
import dev.vitacatalog.search.web.ApiException;

@RestController
class ProductSearchController implements ProductsApi {

	/** Lets the format change later. */
	private static final String CURSOR_PREFIX = "v1:";

	private final ProductSearch search;

	ProductSearchController(ProductSearch search) {
		this.search = search;
	}

	@Override
	public ResponseEntity<ProductPage> searchProducts(String q, String brand, String productType, String form,
			List<String> dietaryTag, Integer limit, String cursor) {
		int offset = cursor == null ? 0 : offset(cursor);
		var criteria = new Criteria(q, brand, productType, form, dietaryTag == null ? List.of() : dietaryTag);
		Page page = search.search(criteria, offset, limit);
		return ResponseEntity.ok(new ProductPage(page.hits().stream().map(ProductSearchController::product).toList())
			.nextCursor(page.more() ? cursor(offset + limit) : null));
	}

	@Override
	public ResponseEntity<QuestionSources> findQuestionSources(UUID productId, String q) {
		Sources sources = search.questionSources(productId.toString(), q)
			.orElseThrow(() -> ApiException.notFound("Product"));
		return ResponseEntity.ok(new QuestionSources(product(sources.product()),
				sources.related().stream().map(ProductSearchController::product).toList()));
	}

	private static Product product(Hit hit) {
		ProductDocument p = hit.product();
		List<Variant> variants = p.variants()
			.stream()
			.map(v -> new Variant(UUID.fromString(v.id()), v.sku(), v.packQuantity(), v.packUnit()))
			.toList();
		return new Product(UUID.fromString(hit.productId()), p.slug(), p.name(), p.brand(), p.productType(), p.form(),
				p.dietaryTags(), variants)
			.description(p.description());
	}

	private static String cursor(int offset) {
		return Base64.getUrlEncoder()
			.withoutPadding()
			.encodeToString((CURSOR_PREFIX + offset).getBytes(StandardCharsets.UTF_8));
	}

	private static int offset(String cursor) {
		try {
			String text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
			if (text.startsWith(CURSOR_PREFIX)) {
				int offset = Integer.parseInt(text.substring(CURSOR_PREFIX.length()));
				if (offset > 0 && offset < ProductSearch.MAX_RESULTS) {
					return offset;
				}
			}
		}
		catch (IllegalArgumentException ex) {
			// Not one of ours: same answer as below.
		}
		throw ApiException.validation(List.of(ApiException.fieldError("/cursor", "invalid-cursor",
				"Use the nextCursor value from a previous page")));
	}

}
