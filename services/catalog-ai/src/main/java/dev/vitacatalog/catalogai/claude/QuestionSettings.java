package dev.vitacatalog.catalogai.claude;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * For shoppers' questions (ADR 0017). The model, timeout and retries are those of {@code catalog-ai.claude}.
 *
 * @param maxTokens includes the model's thinking, which can't be switched off
 */
@Validated
@ConfigurationProperties("catalog-ai.questions")
record QuestionSettings(@NotNull @Pattern(regexp = "low|medium|high|xhigh|max") String effort, @Min(1) long maxTokens) {
}
