package dev.vitacatalog.search.web;

import org.springframework.http.HttpStatus;

/**
 * Problem types named in the OpenAPI spec. Each becomes {@code type: /problems/<slug>}.
 */
public enum ProblemType {

	VALIDATION("validation", HttpStatus.BAD_REQUEST, "Request validation failed"),
	UNAUTHENTICATED("unauthenticated", HttpStatus.UNAUTHORIZED, "A valid access token is required"),
	FORBIDDEN("forbidden", HttpStatus.FORBIDDEN, "The access token does not allow this operation"),
	NOT_FOUND("not-found", HttpStatus.NOT_FOUND, "No such resource"),
	TOKEN_CHECK_UNAVAILABLE("token-check-unavailable", HttpStatus.SERVICE_UNAVAILABLE,
			"Access tokens cannot be checked right now"),
	SEARCH_UNAVAILABLE("search-unavailable", HttpStatus.SERVICE_UNAVAILABLE, "Products cannot be searched right now"),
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
