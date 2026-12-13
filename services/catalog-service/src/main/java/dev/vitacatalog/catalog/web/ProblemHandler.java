package dev.vitacatalog.catalog.web;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import dev.vitacatalog.catalog.api.model.FieldError;
import dev.vitacatalog.catalog.api.model.Problem;

/**
 * Turns every error into an RFC 9457 problem response shaped like the spec's {@code Problem} schema.
 * Messages never echo submitted values: framework messages that might (JSON parse errors, type
 * mismatches, database errors) are replaced with fixed text.
 */
@RestControllerAdvice
class ProblemHandler {

	private static final Logger log = LoggerFactory.getLogger(ProblemHandler.class);

	/** Database constraints that can still trip on a race after the service's own checks passed. */
	private static final Map<String, ProblemType> CONSTRAINT_PROBLEMS = Map.of(
			"product_type_pkey", ProblemType.CODE_TAKEN,
			"attribute_definition_pkey", ProblemType.CODE_TAKEN,
			"product_type_attribute_attribute_code_fkey", ProblemType.IN_USE,
			"product_product_type_code_fkey", ProblemType.IN_USE,
			"product_slug_unique", ProblemType.SLUG_TAKEN,
			"variant_sku_unique", ProblemType.SKU_TAKEN);

	/**
	 * PostgreSQL can't store the NUL character: {@code character_not_in_repertoire} for text columns and
	 * parameters, {@code untranslatable_character} for JSONB. Only a submitted value can cause these.
	 */
	private static final Set<String> UNSTORABLE_TEXT_STATES = Set.of("22021", "22P05");

	@ExceptionHandler(ApiException.class)
	ResponseEntity<Problem> api(ApiException ex) {
		return problem(ex.type(), ex.detail(), ex.errors());
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<Problem> invalidBody(MethodArgumentNotValidException ex) {
		List<FieldError> errors = new ArrayList<>();
		ex.getBindingResult().getFieldErrors().forEach(fe -> errors
			.add(ApiException.fieldError(pointer(fe.getField()), code(fe.getCode()), fe.getDefaultMessage())));
		ex.getBindingResult().getGlobalErrors().forEach(ge -> errors
			.add(ApiException.fieldError("", code(ge.getCode()), ge.getDefaultMessage())));
		return problem(ProblemType.VALIDATION, null, errors);
	}

	/** Method validation through the generated interfaces' {@code @Validated} (path, query and header values). */
	@ExceptionHandler(ConstraintViolationException.class)
	ResponseEntity<Problem> invalidArguments(ConstraintViolationException ex) {
		List<FieldError> errors = new ArrayList<>();
		for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
			if (isReturnValue(violation.getPropertyPath())) {
				// Our own response broke the contract: a server bug, not a client error.
				return internal(ex);
			}
			errors.add(ApiException.fieldError(pointer(violation.getPropertyPath()),
					code(violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName()),
					violation.getMessage()));
		}
		return problem(ProblemType.VALIDATION, null, errors);
	}

	@ExceptionHandler(HandlerMethodValidationException.class)
	ResponseEntity<Problem> invalidHandlerArguments(HandlerMethodValidationException ex) {
		List<FieldError> errors = new ArrayList<>();
		ex.getParameterValidationResults().forEach(result -> {
			String name = result.getMethodParameter().getParameterName();
			result.getResolvableErrors().forEach(error -> errors.add(ApiException.fieldError("/" + name,
					code(error.getCodes() == null || error.getCodes().length == 0 ? null : lastSegment(error.getCodes()[0])),
					error.getDefaultMessage())));
		});
		return problem(ProblemType.VALIDATION, null, errors);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<Problem> unreadable(HttpMessageNotReadableException ex) {
		return problem(ProblemType.VALIDATION, "The request body is not valid JSON for this operation", List.of());
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<Problem> typeMismatch(MethodArgumentTypeMismatchException ex) {
		return problem(ProblemType.VALIDATION, null,
				List.of(ApiException.fieldError("/" + ex.getName(), "type-mismatch", "Value has the wrong type or is not allowed")));
	}

	@ExceptionHandler(MissingRequestHeaderException.class)
	ResponseEntity<Problem> missingHeader(MissingRequestHeaderException ex) {
		if (HttpHeaders.IF_MATCH.equalsIgnoreCase(ex.getHeaderName())) {
			return problem(ProblemType.PRECONDITION_REQUIRED, "Send the ETag from the last read in If-Match", List.of());
		}
		return problem(ProblemType.VALIDATION, null,
				List.of(ApiException.fieldError("/" + ex.getHeaderName(), "required", "Header is required")));
	}

	@ExceptionHandler(ObjectOptimisticLockingFailureException.class)
	ResponseEntity<Problem> concurrentUpdate(ObjectOptimisticLockingFailureException ex) {
		return problem(ProblemType.STALE_VERSION, "Re-read the resource and retry", List.of());
	}

	/** Tomcat parses the query string lazily, so a malformed one fails while the arguments are resolved. */
	@ExceptionHandler(InvalidParameterException.class)
	ResponseEntity<Problem> malformedParameters(InvalidParameterException ex) {
		return problem(ProblemType.VALIDATION, "The query string is malformed", List.of());
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	ResponseEntity<Problem> integrity(DataIntegrityViolationException ex) {
		if (hasUnstorableText(ex)) {
			return problem(ProblemType.VALIDATION, "Text must not contain the NUL character", List.of());
		}
		String constraint = constraintName(ex);
		ProblemType type = constraint == null ? null : CONSTRAINT_PROBLEMS.get(constraint);
		if (type == null) {
			return internal(ex);
		}
		return problem(type, null, List.of());
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<Problem> internal(Exception ex) {
		if (ex instanceof ErrorResponse frameworkError) {
			return framework(frameworkError);
		}
		// The stack trace is needed to fix the bug. Database messages in it can quote submitted values;
		// logback-spring.xml masks them (LogMasker, covered by LogMaskingTests).
		log.error("Unhandled exception", ex);
		return problem(ProblemType.INTERNAL, null, List.of());
	}

	/** Spring MVC's own errors (unknown path, wrong method, unsupported media type, ...). */
	private static ResponseEntity<Problem> framework(ErrorResponse ex) {
		return forStatus(HttpStatus.valueOf(ex.getStatusCode().value()), ex.getHeaders());
	}

	/** For errors that only come with a status. */
	static ResponseEntity<Problem> forStatus(HttpStatus status, HttpHeaders headers) {
		if (status == HttpStatus.INTERNAL_SERVER_ERROR) {
			return problem(ProblemType.INTERNAL, null, List.of());
		}
		if (status == HttpStatus.NOT_FOUND) {
			return problem(ProblemType.NOT_FOUND, null, List.of());
		}
		if (status == HttpStatus.BAD_REQUEST) {
			return problem(ProblemType.VALIDATION, null, List.of());
		}
		Problem body = new Problem("about:blank", status.getReasonPhrase(), status.value());
		return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
	}

	private static ResponseEntity<Problem> problem(ProblemType type, String detail, List<FieldError> errors) {
		Problem body = new Problem(type.uri(), type.title(), type.status().value()).detail(detail);
		if (!errors.isEmpty()) {
			body.setErrors(errors);
		}
		return ResponseEntity.status(type.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
	}

	/** {@code attributes[0].attributeCode} → {@code /attributes/0/attributeCode}. */
	static String pointer(String field) {
		String p = field.replaceAll("\\[(\\d+)]", ".$1").replace("[]", "").replaceAll("<[^>]+>", "");
		return "/" + String.join("/", java.util.Arrays.stream(p.split("\\.")).filter(s -> !s.isEmpty()).toList());
	}

	private static String pointer(Path path) {
		List<String> parts = new ArrayList<>();
		for (Path.Node node : path) {
			if (node.getKind() == ElementKind.METHOD) {
				continue;
			}
			if (node.getIndex() != null) {
				parts.add(String.valueOf(node.getIndex()));
			}
			if (node.getName() != null && !node.getName().startsWith("<")) {
				parts.add(node.getName());
			}
		}
		return "/" + String.join("/", parts);
	}

	private static boolean isReturnValue(Path path) {
		for (Path.Node node : path) {
			if (node.getKind() == ElementKind.RETURN_VALUE) {
				return true;
			}
		}
		return false;
	}

	private static String code(String constraint) {
		if (constraint == null) {
			return "invalid";
		}
		return switch (constraint) {
			case "NotNull", "NotBlank", "NotEmpty" -> "required";
			case "Size" -> "size";
			case "Pattern" -> "pattern";
			case "Min", "Max", "DecimalMin", "DecimalMax", "Positive", "PositiveOrZero" -> "out-of-range";
			default -> constraint.toLowerCase(Locale.ROOT);
		};
	}

	private static String lastSegment(String code) {
		int dot = code.indexOf('.');
		return dot < 0 ? code : code.substring(0, dot);
	}

	private static boolean hasUnstorableText(Throwable ex) {
		for (Throwable t = ex; t != null; t = t.getCause()) {
			if (t instanceof SQLException sql && sql.getSQLState() != null
					&& UNSTORABLE_TEXT_STATES.contains(sql.getSQLState())) {
				return true;
			}
		}
		return false;
	}

	private static String constraintName(Throwable ex) {
		for (Throwable t = ex; t != null; t = t.getCause()) {
			if (t instanceof org.hibernate.exception.ConstraintViolationException cve) {
				return cve.getConstraintName();
			}
		}
		return null;
	}

}
