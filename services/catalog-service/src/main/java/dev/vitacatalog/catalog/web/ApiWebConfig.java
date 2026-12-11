package dev.vitacatalog.catalog.web;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.core.convert.converter.ConverterFactory;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web settings the interface-only generator output leaves to the application:
 * <ul>
 * <li>the spec's server URL ({@code servers: - url: /api/v1}) as a prefix for our controllers;</li>
 * <li>query parameters bound to generated enums by their spec value ({@code ?status=active}),
 * through each enum's {@code fromValue}.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
class ApiWebConfig implements WebMvcConfigurer {

	static final String BASE_PATH = "/api/v1";

	private static final String API_MODEL_PACKAGE = "dev.vitacatalog.catalog.api.model";

	@Override
	public void configurePathMatch(PathMatchConfigurer configurer) {
		configurer.addPathPrefix(BASE_PATH, HandlerTypePredicate.forAnnotation(RestController.class)
			.and(HandlerTypePredicate.forBasePackage("dev.vitacatalog.catalog")));
	}

	@Override
	public void addFormatters(FormatterRegistry registry) {
		registry.addConverterFactory(new SpecValueEnumConverterFactory());
	}

	@SuppressWarnings({ "rawtypes", "unchecked" })
	private static final class SpecValueEnumConverterFactory implements ConverterFactory<String, Enum> {

		@Override
		public <T extends Enum> Converter<String, T> getConverter(Class<T> targetType) {
			if (!API_MODEL_PACKAGE.equals(targetType.getPackageName())) {
				return source -> (T) Enum.valueOf(targetType, source.strip());
			}
			Method fromValue;
			try {
				fromValue = targetType.getMethod("fromValue", String.class);
			}
			catch (NoSuchMethodException ex) {
				throw new IllegalStateException("Generated enum without fromValue: " + targetType.getName(), ex);
			}
			return source -> {
				try {
					return (T) fromValue.invoke(null, source);
				}
				catch (InvocationTargetException ex) {
					// fromValue throws IllegalArgumentException for unknown values: becomes a 400.
					throw ex.getCause() instanceof RuntimeException rte ? rte : new IllegalArgumentException(ex.getCause());
				}
				catch (IllegalAccessException ex) {
					throw new IllegalStateException(ex);
				}
			};
		}

	}

}
