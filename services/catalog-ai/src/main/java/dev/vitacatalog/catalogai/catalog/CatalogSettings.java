package dev.vitacatalog.catalogai.catalog;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param tokenFile holds an access token for catalog-service with the scope {@code catalog:read}. It is read for every
 * request, so whatever issues the token can replace it before it expires (ADR 0010). Not a {@code Path}: Spring
 * can't convert one that starts with {@code ../}.
 */
@Validated
@ConfigurationProperties("catalog-ai.catalog")
record CatalogSettings(@NotNull URI baseUrl, @NotBlank String tokenFile, @NotNull Duration connectTimeout,
		@NotNull Duration readTimeout) {
}
