package dev.vitacatalog.catalog.web;

import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Rejects {@code null} inside the spec's arrays ({@code "dietaryTags": [null]}) while the body is parsed.
 * No array item in the spec is nullable, but bean validation doesn't check it. Free-form attribute
 * values aren't affected: the attribute registry validates those.
 */
@Configuration(proxyBeanMethods = false)
class ApiJsonConfig {

	@Bean
	JsonMapperBuilderCustomizer rejectNullArrayItems() {
		JsonSetter.Value failOnNullItems = JsonSetter.Value.forContentNulls(Nulls.FAIL);
		return builder -> builder.withConfigOverride(List.class, o -> o.setNullHandling(failOnNullItems))
			.withConfigOverride(Set.class, o -> o.setNullHandling(failOnNullItems));
	}

}
