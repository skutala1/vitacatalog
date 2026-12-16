package dev.vitacatalog.catalogai;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

/** Synthetic answers of catalog-service and the Claude API. */
final class Samples {

	static final String MESSAGES = "/v1/messages";

	static final String BATCHES = "/v1/messages/batches";

	static final String BATCH_ID = "msgbatch_synthetic";

	static final String LABEL = """
			Synthetic Vitamin D3 softgels.
			Each softgel contains
			0.05 mg cholecalciferol. 120 softgels.""";

	private static final JsonMapper JSON = new JsonMapper();

	private Samples() {
	}

	/** The product type {@code vitamin} with one attribute of every data type. */
	static void vitamin(FakeServer catalog) {
		productType(catalog, "vitamin", "flavor", "is_chewable", "potency_per_serving", "primary_ingredient", "servings",
				"warnings");
		// Two pages, one attribute that vitamins don't have, and not in code order: catalog-ai sorts them itself.
		catalog.answer("/attribute-definitions?status=active&limit=100", 200, page("page-2",
				definition("warnings", "string_list", "product", Map.of()),
				definition("is_chewable", "boolean", "product", Map.of()),
				definition("potency_per_serving", "decimal", "product",
						Map.of("unit", "mg", "constraints", Map.of("min", 0, "max", 1000)))));
		catalog.answer("/attribute-definitions?status=active&limit=100&cursor=page-2", 200, page(null,
				definition("servings", "integer", "variant", Map.of()),
				definition("primary_ingredient", "string", "product",
						Map.of("constraints", Map.of("maxLength", 20, "pattern", "[a-z ]+"))),
				definition("protein_source", "string", "product", Map.of()),
				definition("flavor", "enum", "variant", Map.of("allowedValues", List.of("unflavored", "vanilla")))));
	}

	static void productType(FakeServer catalog, String code, String... attributes) {
		catalog.answer("/product-types/" + code, 200, JSON.writeValueAsString(Map.of("code", code, "name", "Synthetic type",
				"status", "active", "version", 0, "createdAt", "2026-12-13T10:00:00Z", "updatedAt", "2026-12-13T10:00:00Z",
				"attributes", List.of(attributes)
					.stream()
					.map(attribute -> Map.of("attributeCode", attribute, "required", false, "level", "product"))
					.toList())));
	}

	/** Claude's answer with these findings; see {@link #finding}. */
	static String findings(String... findings) {
		return message("end_turn", "{\"findings\":[" + String.join(",", findings) + "]}");
	}

	static String finding(String code, String jsonValue, String quote) {
		return "{\"attributeCode\":\"%s\",\"value\":%s,\"quote\":%s}".formatted(code, jsonValue, JSON.writeValueAsString(quote));
	}

	static String message(String stopReason, String text) {
		return message("claude-opus-5-5", stopReason, text);
	}

	static String message(String model, String stopReason, String text) {
		return JSON.writeValueAsString(Map.of("id", "msg_synthetic", "type", "message", "role", "assistant", "model", model,
				"stop_reason", stopReason, "content",
				List.of(Map.of("type", "thinking", "thinking", "", "signature", "synthetic"), Map.of("type", "text", "text", text)),
				"usage", Map.of("input_tokens", 40, "cache_creation_input_tokens", 1100, "cache_read_input_tokens", 60,
						"output_tokens", 300)));
	}

	/** A batch that was just created. */
	static String batch() {
		return """
				{"id": "%s", "type": "message_batch", "processing_status": "in_progress",
				 "request_counts": {"processing": 1, "succeeded": 0, "errored": 0, "canceled": 0, "expired": 0},
				 "created_at": "2026-12-13T10:00:00Z", "expires_at": "2026-12-14T10:00:00Z", "ended_at": null,
				 "archived_at": null, "cancel_initiated_at": null, "results_url": null}""".formatted(BATCH_ID);
	}

	/**
	 * The batch is finished. Its results are in reverse order, as a reminder that Claude promises no order.
	 *
	 * @param resultForLabel gets the user message and returns a result, see {@link #succeeded}; null leaves it out
	 */
	static void endBatch(FakeServer claude, Function<String, String> resultForLabel) {
		claude.answer(BATCHES + "/" + BATCH_ID, 200, batch().replace("in_progress", "ended"));
		claude.answer(BATCHES + "/" + BATCH_ID + "/results", 200, () -> {
			List<Map<String, Object>> submitted = claude.requests()
				.stream()
				.filter(request -> request.target().equals(BATCHES))
				.map(request -> JsonPath.<List<Map<String, Object>>>read(request.body(), "$.requests"))
				.toList()
				.getLast();
			return submitted.reversed().stream().map(label -> {
				String result = resultForLabel.apply(JsonPath.read(label, "$.params.messages[0].content"));
				return result == null ? "" : "{\"custom_id\":\"" + label.get("custom_id") + "\",\"result\":" + result + "}\n";
			}).collect(Collectors.joining());
		});
	}

	static String succeeded(String message) {
		return "{\"type\":\"succeeded\",\"message\":" + message + "}";
	}

	/** An API error whose message quotes the request, as a real one can. */
	static String error(String type) {
		return JSON.writeValueAsString(
				Map.of("type", "error", "error", Map.of("type", type, "message", "Problem with: " + LABEL)));
	}

	private static String page(String nextCursor, String... definitions) {
		String items = List.of(definitions).stream().collect(Collectors.joining(","));
		return "{\"items\":[" + items + "],\"nextCursor\":" + (nextCursor == null ? "null" : '"' + nextCursor + '"') + "}";
	}

	private static String definition(String code, String dataType, String level, Map<String, Object> extra) {
		Map<String, Object> definition = new java.util.LinkedHashMap<>(Map.of("code", code, "label", "Label of " + code,
				"dataType", dataType, "level", level, "filterable", false, "searchable", false, "status", "active",
				"version", 0));
		definition.put("createdAt", "2026-12-13T10:00:00Z");
		definition.put("updatedAt", "2026-12-13T10:00:00Z");
		// catalog-service may send nulls for what isn't set.
		definition.put("unit", null);
		definition.put("allowedValues", null);
		definition.put("constraints", null);
		definition.putAll(extra);
		return JSON.writeValueAsString(definition);
	}

}
