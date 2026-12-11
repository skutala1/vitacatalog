package dev.vitacatalog.catalog.registry;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import dev.vitacatalog.catalog.api.ProductTypesApi;
import dev.vitacatalog.catalog.api.model.ProductType;
import dev.vitacatalog.catalog.api.model.ProductTypeCreate;
import dev.vitacatalog.catalog.api.model.ProductTypeList;
import dev.vitacatalog.catalog.api.model.ProductTypeUpdate;
import dev.vitacatalog.catalog.api.model.RegistryStatus;
import dev.vitacatalog.catalog.web.ETags;

/** HTTP mapping comes from the generated interface (spec-first, ADR 0003). */
@RestController
class ProductTypesController implements ProductTypesApi {

	private final ProductTypeService service;

	ProductTypesController(ProductTypeService service) {
		this.service = service;
	}

	@Override
	public ResponseEntity<ProductTypeList> listProductTypes(RegistryStatus status) {
		return ResponseEntity.ok(service.list(status));
	}

	@Override
	public ResponseEntity<ProductType> createProductType(ProductTypeCreate request) {
		ProductType created = service.create(request);
		var location = ServletUriComponentsBuilder.fromCurrentRequestUri()
			.path("/{code}")
			.buildAndExpand(created.getCode())
			.toUri();
		return ResponseEntity.created(location).eTag(ETags.of(created.getVersion())).body(created);
	}

	@Override
	public ResponseEntity<ProductType> getProductType(String productTypeCode) {
		return withETag(service.get(productTypeCode));
	}

	@Override
	public ResponseEntity<ProductType> updateProductType(String productTypeCode, String ifMatch, ProductTypeUpdate request) {
		return withETag(service.update(productTypeCode, ifMatch, request));
	}

	@Override
	public ResponseEntity<ProductType> deprecateProductType(String productTypeCode, String ifMatch) {
		return withETag(service.deprecate(productTypeCode, ifMatch));
	}

	@Override
	public ResponseEntity<Void> deleteProductType(String productTypeCode, String ifMatch) {
		service.delete(productTypeCode, ifMatch);
		return ResponseEntity.noContent().build();
	}

	private static ResponseEntity<ProductType> withETag(ProductType body) {
		return ResponseEntity.ok().eTag(ETags.of(body.getVersion())).body(body);
	}

}
