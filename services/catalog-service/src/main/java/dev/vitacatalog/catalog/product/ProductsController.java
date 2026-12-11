package dev.vitacatalog.catalog.product;

import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import dev.vitacatalog.catalog.api.ProductsApi;
import dev.vitacatalog.catalog.api.model.ActivationRequest;
import dev.vitacatalog.catalog.api.model.DietaryTag;
import dev.vitacatalog.catalog.api.model.LifecycleState;
import dev.vitacatalog.catalog.api.model.Product;
import dev.vitacatalog.catalog.api.model.ProductCreate;
import dev.vitacatalog.catalog.api.model.ProductForm;
import dev.vitacatalog.catalog.api.model.ProductPage;
import dev.vitacatalog.catalog.api.model.ProductUpdate;
import dev.vitacatalog.catalog.web.ETags;

/** HTTP mapping comes from the generated interface (spec-first, ADR 0003). */
@RestController
class ProductsController implements ProductsApi {

	private final ProductService service;

	ProductsController(ProductService service) {
		this.service = service;
	}

	@Override
	public ResponseEntity<ProductPage> listProducts(String slug, String productType, String brand, ProductForm form,
			List<DietaryTag> dietaryTag, LifecycleState lifecycleState, Integer limit, String cursor) {
		var filter = new ProductSearch.Filter(slug, productType, brand, ProductMapper.fromApi(form),
				ProductMapper.fromApi(dietaryTag), ProductMapper.fromApi(lifecycleState));
		return ResponseEntity.ok(service.list(filter, limit, cursor));
	}

	@Override
	public ResponseEntity<Product> createProduct(ProductCreate request) {
		Product created = service.create(request);
		var location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").buildAndExpand(created.getId()).toUri();
		return ResponseEntity.created(location).eTag(ETags.of(created.getVersion())).body(created);
	}

	@Override
	public ResponseEntity<Product> getProduct(UUID productId) {
		return withETag(service.get(productId));
	}

	@Override
	public ResponseEntity<Product> updateProduct(UUID productId, String ifMatch, ProductUpdate request) {
		return withETag(service.update(productId, ifMatch, request));
	}

	@Override
	public ResponseEntity<Void> deleteProduct(UUID productId, String ifMatch) {
		service.delete(productId, ifMatch);
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<Product> activateProduct(UUID productId, String ifMatch, ActivationRequest request) {
		return withETag(service.activate(productId, ifMatch, request));
	}

	@Override
	public ResponseEntity<Product> discontinueProduct(UUID productId, String ifMatch) {
		return withETag(service.discontinue(productId, ifMatch));
	}

	@Override
	public ResponseEntity<Product> reactivateProduct(UUID productId, String ifMatch, ActivationRequest request) {
		return withETag(service.reactivate(productId, ifMatch, request));
	}

	private static ResponseEntity<Product> withETag(Product body) {
		return ResponseEntity.ok().eTag(ETags.of(body.getVersion())).body(body);
	}

}
