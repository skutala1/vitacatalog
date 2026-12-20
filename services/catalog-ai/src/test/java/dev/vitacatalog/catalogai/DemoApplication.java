package dev.vitacatalog.catalogai;

import org.springframework.boot.SpringApplication;

/**
 * Runs the service for free, with fake servers instead of Claude and catalog-service (see README.md). The fake Claude
 * gives the same answer to every label: two good values for {@link Samples#LABEL} and one that fails a check. The
 * database is a throwaway container.
 */
public class DemoApplication {

	public static void main(String[] args) {
		FakeServer catalog = new FakeServer();
		Samples.vitamin(catalog);
		// One product to ask about. The fake Claude cites nothing, so every question gets "not-in-sources".
		FakeServer search = new FakeServer();
		search.answer("/products/22222222-2222-4222-8222-222222222222/question-sources", 200, """
				{"product": {"id": "22222222-2222-4222-8222-222222222222", "slug": "d3-softgels", "name": "D3 Softgels",
				 "brand": "Vitacat Basics", "productType": "vitamin", "form": "softgel", "dietaryTags": ["vegan"],
				 "description": null, "variants": [{"id": "33333333-3333-4333-8333-333333333333", "sku": "VC-60",
				 "packQuantity": 60, "packUnit": "count"}]}, "related": []}""");
		FakeServer claude = new FakeServer();
		String answer = Samples.findings(
				Samples.finding("potency_per_serving", "0.05", "0.05 mg cholecalciferol"),
				Samples.finding("primary_ingredient", "\"cholecalciferol\"", "cholecalciferol"),
				Samples.finding("flavor", "\"chocolate\"", "softgels"));
		claude.answer(Samples.MESSAGES, 200, answer);
		claude.answer(Samples.BATCHES, 200, Samples.batch());
		Samples.endBatch(claude, label -> Samples.succeeded(answer));

		SpringApplication application = new SpringApplication(CatalogAiApplication.class, TestDatabase.class);
		application.setAdditionalProfiles("local");
		application.run("--catalog-ai.catalog.base-url=" + catalog.uri(), "--catalog-ai.claude.fake-server=" + claude.uri(),
				"--catalog-ai.backfill.collect-interval=5s",
				// The fake catalog doesn't check tokens, so our own callers' token will do.
				"--catalog-ai.catalog.token-file=target/dev-auth/token",
				"--catalog-ai.search.base-url=" + search.uri(), "--catalog-ai.search.token-file=target/dev-auth/token");
	}

}
