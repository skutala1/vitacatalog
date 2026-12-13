package dev.vitacatalog.catalog.web;

import org.springframework.http.HttpStatus;

/**
 * Problem types named in the OpenAPI spec. Each becomes {@code type: /problems/<slug>}.
 */
public enum ProblemType {

	VALIDATION("validation", HttpStatus.BAD_REQUEST, "Request validation failed"),
	UNAUTHENTICATED("unauthenticated", HttpStatus.UNAUTHORIZED, "A valid access token is required"),
	FORBIDDEN("forbidden", HttpStatus.FORBIDDEN, "The access token does not allow this operation"),
	NOT_FOUND("not-found", HttpStatus.NOT_FOUND, "No such resource"),
	STALE_VERSION("stale-version", HttpStatus.PRECONDITION_FAILED, "If-Match does not match the current version"),
	PRECONDITION_REQUIRED("precondition-required", HttpStatus.PRECONDITION_REQUIRED, "If-Match header is required"),
	CODE_TAKEN("code-taken", HttpStatus.CONFLICT, "The code is already in use"),
	IN_USE("in-use", HttpStatus.CONFLICT, "The resource is in use"),
	ATTRIBUTE_DEPRECATED("attribute-deprecated", HttpStatus.CONFLICT, "Deprecated attributes cannot be newly used"),
	ATTRIBUTE_IN_USE("attribute-in-use", HttpStatus.CONFLICT, "Attributes with stored values cannot be removed"),
	DEFINITION_CHANGE_CONFLICTS_WITH_DATA("definition-change-conflicts-with-data", HttpStatus.CONFLICT,
			"The change would invalidate stored values"),
	SLUG_TAKEN("slug-taken", HttpStatus.CONFLICT, "The slug is already in use"),
	SKU_TAKEN("sku-taken", HttpStatus.CONFLICT, "The SKU is already in use"),
	INVALID_TRANSITION("invalid-transition", HttpStatus.CONFLICT, "The lifecycle change is not allowed from the current state"),
	INVALID_STATE("invalid-state", HttpStatus.CONFLICT, "The operation is not allowed in the current state"),
	ACTIVATION_REQUIREMENTS_UNMET("activation-requirements-unmet", HttpStatus.CONFLICT, "Activation requirements are not met"),
	FIELD_IMMUTABLE("field-immutable", HttpStatus.CONFLICT, "The field can no longer change"),
	NOT_DELETABLE("not-deletable", HttpStatus.CONFLICT, "Only draft resources can be deleted"),
	LAST_ACTIVE_VARIANT("last-active-variant", HttpStatus.CONFLICT, "An active product needs at least one active variant"),
	PRODUCT_TYPE_DEPRECATED("product-type-deprecated", HttpStatus.CONFLICT, "Deprecated product types cannot be given to products"),
	TOKEN_CHECK_UNAVAILABLE("token-check-unavailable", HttpStatus.SERVICE_UNAVAILABLE, "Access tokens cannot be checked right now"),
	INTERNAL("internal", HttpStatus.INTERNAL_SERVER_ERROR, "Internal error");

	private final String slug;

	private final HttpStatus status;

	private final String title;

	ProblemType(String slug, HttpStatus status, String title) {
		this.slug = slug;
		this.status = status;
		this.title = title;
	}

	public String uri() {
		return "/problems/" + slug;
	}

	public HttpStatus status() {
		return status;
	}

	public String title() {
		return title;
	}

}
