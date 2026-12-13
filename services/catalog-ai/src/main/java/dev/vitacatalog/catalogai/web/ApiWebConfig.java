package dev.vitacatalog.catalogai.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Serves our controllers under the spec's server URL ({@code servers: - url: /api/v1}). */
@Configuration(proxyBeanMethods = false)
class ApiWebConfig implements WebMvcConfigurer {

	static final String BASE_PATH = "/api/v1";

	@Override
	public void configurePathMatch(PathMatchConfigurer configurer) {
		configurer.addPathPrefix(BASE_PATH, HandlerTypePredicate.forAnnotation(RestController.class)
			.and(HandlerTypePredicate.forBasePackage("dev.vitacatalog.catalogai")));
	}

}
