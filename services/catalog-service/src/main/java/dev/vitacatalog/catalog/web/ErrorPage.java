package dev.vitacatalog.catalog.web;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

import dev.vitacatalog.catalog.api.model.Problem;

/**
 * Problem responses for errors raised outside Spring MVC, for example by Spring Security's firewall. Replaces Spring
 * Boot's default page, which has another format and repeats the requested path.
 * <p>
 * Not part of the API: only the server's own error dispatch gets here. {@code SecurityConfig} refuses direct requests.
 */
@Controller
class ErrorPage implements ErrorController {

	@RequestMapping("${spring.web.error.path:/error}")
	ResponseEntity<Problem> error(HttpServletRequest request) {
		Object code = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
		HttpStatus status = code instanceof Integer value ? HttpStatus.resolve(value) : null;
		return ProblemHandler.forStatus(status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status, HttpHeaders.EMPTY);
	}

}
