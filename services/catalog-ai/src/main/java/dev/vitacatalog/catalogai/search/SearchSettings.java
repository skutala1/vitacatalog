package dev.vitacatalog.catalogai.search;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param tokenFile holds an access token for search-indexer with the scope {@code catalog:read} (ADR 0017). It is read
 * for every request, as the catalog token is. Not a {@code Path}: Spring can't convert one that starts with {@code ../}.
 */
@Validated
@ConfigurationProperties("catalog-ai.search")
record SearchSettings(@NotNull URI baseUrl, @NotBlank String tokenFile, @NotNull Duration connectTimeout,
		@NotNull Duration readTimeout) {
}
