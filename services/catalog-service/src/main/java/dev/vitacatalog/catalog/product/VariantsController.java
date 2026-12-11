package dev.vitacatalog.catalog.product;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import dev.vitacatalog.catalog.api.VariantsApi;
import dev.vitacatalog.catalog.api.model.Variant;
import dev.vitacatalog.catalog.api.model.VariantCreate;
import dev.vitacatalog.catalog.api.model.VariantList;
import dev.vitacatalog.catalog.api.model.VariantUpdate;
import dev.vitacatalog.catalog.web.ETags;

/** HTTP mapping comes from the generated interface (spec-first, ADR 0003). */
@RestController
class VariantsController implements VariantsApi {

	private final VariantService service;

	VariantsController(VariantService service) {
		this.service = service;
	}

	@Override
	public ResponseEntity<VariantList> listVariants(UUID productId) {
		return ResponseEntity.ok(service.list(productId));
	}

	@Override
	public ResponseEntity<Variant> createVariant(UUID productId, VariantCreate request) {
		Variant created = service.create(productId, request);
		var location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").buildAndExpand(created.getId()).toUri();
		return ResponseEntity.created(location).eTag(ETags.of(created.getVersion())).body(created);
	}

	@Override
	public ResponseEntity<Variant> getVariant(UUID productId, UUID variantId) {
		return withETag(service.get(productId, variantId));
	}

	@Override
	public ResponseEntity<Variant> updateVariant(UUID productId, UUID variantId, String ifMatch, VariantUpdate request) {
		return withETag(service.update(productId, variantId, ifMatch, request));
	}

	@Override
	public ResponseEntity<Void> deleteVariant(UUID productId, UUID variantId, String ifMatch) {
		service.delete(productId, variantId, ifMatch);
		return ResponseEntity.noContent().build();
	}

	@Override
	public ResponseEntity<Variant> activateVariant(UUID productId, UUID variantId, String ifMatch) {
		return withETag(service.activate(productId, variantId, ifMatch));
	}

	@Override
	public ResponseEntity<Variant> discontinueVariant(UUID productId, UUID variantId, String ifMatch) {
		return withETag(service.discontinue(productId, variantId, ifMatch));
	}

	private static ResponseEntity<Variant> withETag(Variant body) {
		return ResponseEntity.ok().eTag(ETags.of(body.getVersion())).body(body);
	}

}
