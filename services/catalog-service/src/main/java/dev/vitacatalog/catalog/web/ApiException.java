package dev.vitacatalog.catalog.web;

import java.util.List;

import dev.vitacatalog.catalog.api.model.FieldError;

/**
 * A request that the service refuses with a problem response from the spec.
 * Detail and field messages must never echo submitted values.
 */
public class ApiException extends RuntimeException {

	private final ProblemType type;

	private final String detail;

	private final List<FieldError> errors;

	public ApiException(ProblemType type, String detail, List<FieldError> errors) {
		super(type.uri() + (detail == null ? "" : ": " + detail));
		this.type = type;
		this.detail = detail;
		this.errors = List.copyOf(errors);
	}

	public ApiException(ProblemType type, String detail) {
		this(type, detail, List.of());
	}

	public static ApiException notFound(String what) {
		return new ApiException(ProblemType.NOT_FOUND, what + " not found");
	}

	public static ApiException validation(List<FieldError> errors) {
		return new ApiException(ProblemType.VALIDATION, null, errors);
	}

	public static FieldError fieldError(String pointer, String code, String message) {
		return new FieldError(pointer, code).message(message);
	}

	public ProblemType type() {
		return type;
	}

	public String detail() {
		return detail;
	}

	public List<FieldError> errors() {
		return errors;
	}

}
