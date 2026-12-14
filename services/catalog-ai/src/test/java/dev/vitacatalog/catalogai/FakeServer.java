package dev.vitacatalog.catalogai;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** Stands in for an HTTP API on a free local port: answers with fixed JSON per path (and query) and records the requests. */
final class FakeServer {

	record Request(String method, String target, Headers headers, String body) {
	}

	private record Answer(int status, Supplier<String> json) {
	}

	private final HttpServer server;

	private final Map<String, Answer> answers = new ConcurrentHashMap<>();

	private final List<Request> requests = new CopyOnWriteArrayList<>();

	FakeServer() {
		try {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		server.createContext("/", this::handle);
		server.start();
	}

	URI uri() {
		return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
	}

	/** @param target path, plus the query if it matters */
	void answer(String target, int status, String json) {
		answer(target, status, () -> json);
	}

	/** @param json made for every request */
	void answer(String target, int status, Supplier<String> json) {
		answers.put(target, new Answer(status, json));
	}

	/** Closes the connection without an answer. */
	void hangUp(String target) {
		answers.put(target, new Answer(-1, () -> ""));
	}

	List<Request> requests() {
		return requests;
	}

	void reset() {
		answers.clear();
		requests.clear();
	}

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			String target = exchange.getRequestURI().toString();
			requests.add(new Request(exchange.getRequestMethod(), target, exchange.getRequestHeaders(),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			Answer answer = answers.getOrDefault(target, answers.getOrDefault(exchange.getRequestURI().getPath(),
					new Answer(404, () -> "{\"type\":\"/problems/not-found\",\"title\":\"No such resource\",\"status\":404}")));
			if (answer.status() < 0) {
				return;
			}
			byte[] body = answer.json().get().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(answer.status(), body.length);
			exchange.getResponseBody().write(body);
		}
	}

}
