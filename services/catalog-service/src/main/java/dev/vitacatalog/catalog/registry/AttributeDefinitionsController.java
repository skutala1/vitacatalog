package dev.vitacatalog.catalog.registry;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import dev.vitacatalog.catalog.api.AttributeDefinitionsApi;
import dev.vitacatalog.catalog.api.model.AttributeDefinition;
import dev.vitacatalog.catalog.api.model.AttributeDefinitionCreate;
import dev.vitacatalog.catalog.api.model.AttributeDefinitionPage;
import dev.vitacatalog.catalog.api.model.AttributeDefinitionUpdate;
import dev.vitacatalog.catalog.api.model.AttributeLevel;
import dev.vitacatalog.catalog.api.model.RegistryStatus;
import dev.vitacatalog.catalog.web.ETags;

/** HTTP mapping comes from the generated interface (spec-first, ADR 0003). */
@RestController
class AttributeDefinitionsController implements AttributeDefinitionsApi {

	private final AttributeDefinitionService service;

	AttributeDefinitionsController(AttributeDefinitionService service) {
		this.service = service;
	}

	@Override
	public ResponseEntity<AttributeDefinitionPage> listAttributeDefinitions(AttributeLevel level, RegistryStatus status,
			Integer limit, String cursor) {
		return ResponseEntity.ok(service.list(level, status, limit, cursor));
	}

	@Override
	public ResponseEntity<AttributeDefinition> createAttributeDefinition(AttributeDefinitionCreate request) {
		AttributeDefinition created = service.create(request);
		var location = ServletUriComponentsBuilder.fromCurrentRequestUri()
			.path("/{code}")
			.buildAndExpand(created.getCode())
			.toUri();
		return ResponseEntity.created(location).eTag(ETags.of(created.getVersion())).body(created);
	}

	@Override
	public ResponseEntity<AttributeDefinition> getAttributeDefinition(String attributeCode) {
		return withETag(service.get(attributeCode));
	}

	@Override
	public ResponseEntity<AttributeDefinition> updateAttributeDefinition(String attributeCode, String ifMatch,
			AttributeDefinitionUpdate request) {
		return withETag(service.update(attributeCode, ifMatch, request));
	}

	@Override
	public ResponseEntity<AttributeDefinition> deprecateAttributeDefinition(String attributeCode, String ifMatch) {
		return withETag(service.deprecate(attributeCode, ifMatch));
	}

	@Override
	public ResponseEntity<Void> deleteAttributeDefinition(String attributeCode, String ifMatch) {
		service.delete(attributeCode, ifMatch);
		return ResponseEntity.noContent().build();
	}

	private static ResponseEntity<AttributeDefinition> withETag(AttributeDefinition body) {
		return ResponseEntity.ok().eTag(ETags.of(body.getVersion())).body(body);
	}

}
