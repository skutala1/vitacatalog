package dev.vitacatalog.catalog.web;

import org.springframework.http.HttpStatus;

/**
 * Problem types named in the OpenAPI spec. Each becomes {@code type: /problems/<slug>}.
 */
public enum ProblemType {

	VALIDATION("validation", HttpStatus.BAD_REQUEST, "Request validation failed"),
	NOT_FOUND("not-found", HttpStatus.NOT_FOUND, "No such resource"),
	STALE_VERSION("stale-version", HttpStatus.PRECONDITION_FAILED, "If-Match does not match the current version"),
	PRECONDITION_REQUIRED("precondition-required", HttpStatus.PRECONDITION_REQUIRED, "If-Match header is required"),
	CODE_TAKEN("code-taken", HttpStatus.CONFLICT, "The code is already in use"),
	IN_USE("in-use", HttpStatus.CONFLICT, "The resource is in use"),
	ATTRIBUTE_DEPRECATED("attribute-deprecated", HttpStatus.CONFLICT, "Deprecated attributes cannot be newly used"),
	ATTRIBUTE_IN_USE("attribute-in-use", HttpStatus.CONFLICT, "Attributes with stored values cannot be removed"),
	DEFINITION_CHANGE_CONFLICTS_WITH_DATA("definition-change-conflicts-with-data", HttpStatus.CONFLICT,
			"The change would invalidate stored values"),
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
