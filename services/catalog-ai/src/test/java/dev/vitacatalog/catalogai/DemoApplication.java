package dev.vitacatalog.catalogai;

import org.springframework.boot.SpringApplication;

/**
 * Runs the service for free, with fake servers instead of Claude and catalog-service (see README.md). The fake Claude
 * gives the same answer to every label: two good values for {@link Samples#LABEL} and one that fails a check.
 */
public class DemoApplication {

	public static void main(String[] args) {
		FakeServer catalog = new FakeServer();
		Samples.vitamin(catalog);
		FakeServer claude = new FakeServer();
		claude.answer(Samples.MESSAGES, 200, Samples.findings(
				Samples.finding("potency_per_serving", "0.05", "0.05 mg cholecalciferol"),
				Samples.finding("primary_ingredient", "\"cholecalciferol\"", "cholecalciferol"),
				Samples.finding("flavor", "\"chocolate\"", "softgels")));

		SpringApplication application = new SpringApplication(CatalogAiApplication.class);
		application.setAdditionalProfiles("local");
		application.run("--catalog-ai.catalog.base-url=" + catalog.uri(), "--catalog-ai.claude.fake-server=" + claude.uri(),
				// The fake catalog doesn't check tokens, so our own callers' token will do.
				"--catalog-ai.catalog.token-file=target/dev-auth/token");
	}

}
