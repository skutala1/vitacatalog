package dev.vitacatalog.catalogai.web;

import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import dev.vitacatalog.catalogai.api.model.FieldError;
import dev.vitacatalog.catalogai.api.model.Problem;

/**
 * Turns every error into an RFC 9457 problem response shaped like the spec's {@code Problem} schema, as in
 * catalog-service. Messages never echo submitted values.
 */
@RestControllerAdvice
class ProblemHandler {

	private static final Logger log = LoggerFactory.getLogger(ProblemHandler.class);

	@ExceptionHandler(ApiException.class)
	ResponseEntity<Problem> api(ApiException ex) {
		return problem(ex.type(), ex.detail(), ex.errors());
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<Problem> invalidBody(MethodArgumentNotValidException ex) {
		return problem(ProblemType.VALIDATION, null, ex.getBindingResult().getFieldErrors().stream()
			.map(fe -> ApiException.fieldError(pointer(fe.getField()), code(fe.getCode()), fe.getDefaultMessage()))
			.toList());
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<Problem> unreadable(HttpMessageNotReadableException ex) {
		return problem(ProblemType.VALIDATION, "The request body is not valid JSON for this operation", List.of());
	}

	/** A path parameter of the wrong type. The exception's message quotes the value, so it isn't used. */
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<Problem> invalidParameter(MethodArgumentTypeMismatchException ex) {
		return problem(ProblemType.VALIDATION, "Invalid value for parameter " + ex.getName(), List.of());
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<Problem> internal(Exception ex) {
		if (ex instanceof ErrorResponse frameworkError) {
			return framework(frameworkError);
		}
		log.error("Unhandled exception", ex);
		return problem(ProblemType.INTERNAL, null, List.of());
	}

	/** Spring MVC's own errors (unknown path, wrong method, unsupported media type, ...). */
	private static ResponseEntity<Problem> framework(ErrorResponse ex) {
		HttpStatus status = HttpStatus.valueOf(ex.getStatusCode().value());
		if (status == HttpStatus.NOT_FOUND) {
			return problem(ProblemType.NOT_FOUND, null, List.of());
		}
		if (status == HttpStatus.BAD_REQUEST) {
			return problem(ProblemType.VALIDATION, null, List.of());
		}
		Problem body = new Problem("about:blank", status.getReasonPhrase(), status.value());
		return ResponseEntity.status(status).headers(ex.getHeaders()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
	}

	private static ResponseEntity<Problem> problem(ProblemType type, String detail, List<FieldError> errors) {
		Problem body = new Problem(type.uri(), type.title(), type.status().value()).detail(detail);
		if (!errors.isEmpty()) {
			body.setErrors(errors);
		}
		return ResponseEntity.status(type.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
	}

	/** {@code items[2].labelText} becomes {@code /items/2/labelText}. */
	private static String pointer(String field) {
		return "/" + field.replace("[", "/").replace("]", "").replace('.', '/');
	}

	private static String code(String constraint) {
		if (constraint == null) {
			return "invalid";
		}
		return constraint.equals("NotNull") ? "required" : constraint.toLowerCase(Locale.ROOT);
	}

}
