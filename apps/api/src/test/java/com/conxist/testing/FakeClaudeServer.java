package com.conxist.testing;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A stand-in for Anthropic's Messages API on localhost, so the real Claude adapter can be tried without a key or a
 * bill. The first turn of a run that offers {@code list_sources} asks for it; then it answers with a line of text.
 * Every request body is kept for tests to read.
 */
public final class FakeClaudeServer implements AutoCloseable {

    /** The key the fake accepts; any other gets a 401, as Anthropic would. */
    public static final String KEY = "fake-anthropic-key";
    /** Keys that start with this are accepted too, so a person trying the dev app can paste one of their own making. */
    public static final String ANY_KEY_PREFIX = "sk-ant-fake-";

    private final HttpServer server;
    private final JsonMapper json = JsonMapper.builder().build();
    private final List<JsonNode> requests = Collections.synchronizedList(new ArrayList<>());
    private volatile String declineWith;
    private volatile boolean silent;
    private volatile java.time.Duration wait;
    private volatile boolean garbled;

    public FakeClaudeServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", this::messages);
        server.createContext("/v1/models", this::models);
        server.start();
    }

    public URI baseUrl() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    public List<JsonNode> requests() {
        return List.copyOf(requests);
    }

    /** From now on every answer waits this long first, to try a time limit. */
    public void slow(java.time.Duration wait) {
        this.wait = wait;
    }

    /** From now on every answer is text the library cannot read. */
    public void garble() {
        garbled = true;
    }

    /** From now on every answer is a refusal that says why, as when a model declines. */
    public void decline() {
        declineWith = "refusal";
    }

    /** From now on every answer ends without any content. */
    public void sayNothing() {
        silent = true;
    }

    /** The models the fake offers, newest first, as Anthropic's Models API lists them. */
    public static final List<Map<String, String>> MODELS = List.of(
            Map.of("id", "claude-fable-5-2", "display_name", "Claude Fable 5.2"),
            Map.of("id", "claude-opus-5-5", "display_name", "Claude Opus 5.5"),
            Map.of("id", "claude-sonnet-5-5", "display_name", "Claude Sonnet 5.5"),
            Map.of("id", "claude-haiku-5-5", "display_name", "Claude Haiku 5.5"),
            Map.of("id", "claude-opus-5", "display_name", "Claude Opus 5"),
            Map.of("id", "claude-haiku-4-5", "display_name", "Claude Haiku 4.5"));

    private static boolean accepted(HttpExchange exchange) {
        String key = exchange.getRequestHeaders().getFirst("x-api-key");
        String bearer = exchange.getRequestHeaders().getFirst("Authorization");
        String sent = key != null ? key : bearer != null && bearer.startsWith("Bearer ") ? bearer.substring(7) : "";
        return KEY.equals(sent) || sent.startsWith(ANY_KEY_PREFIX);
    }

    private void models(HttpExchange exchange) throws IOException {
        if (!accepted(exchange)) {
            send(exchange, 401, Map.of("type", "error",
                    "error", Map.of("type", "authentication_error", "message", "invalid x-api-key")));
            return;
        }
        List<Map<String, Object>> data = MODELS.stream().map(model -> Map.<String, Object>of("type", "model",
                "id", model.get("id"), "display_name", model.get("display_name"),
                "created_at", "2026-11-01T00:00:00Z")).toList();
        send(exchange, 200, Map.of("data", data, "has_more", false,
                "first_id", MODELS.getFirst().get("id"), "last_id", MODELS.getLast().get("id")));
    }

    private void messages(HttpExchange exchange) throws IOException {
        if (!accepted(exchange)) {
            send(exchange, 401, Map.of("type", "error",
                    "error", Map.of("type", "authentication_error", "message", "invalid x-api-key")));
            return;
        }
        JsonNode request = json.readTree(exchange.getRequestBody().readAllBytes());
        requests.add(request);
        if (wait != null) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (garbled) {
            byte[] body = "{\"content\": 42, \"secret\": \"customer words\"".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
            return;
        }
        String model = request.path("model").asString();
        if (declineWith != null) {
            send(exchange, 200, message(model, List.of(Map.of("type", "text", "text", "I can't help with that.")),
                    declineWith));
            return;
        }
        if (silent) {
            send(exchange, 200, message(model, List.of(), "end_turn"));
            return;
        }
        for (JsonNode tool : request.path("tools")) {
            if ("give_draft".equals(tool.path("name").asString())) {
                // Tuga drafting (ADR 0029): the fake model answers with a fixed draft through the draft tool.
                send(exchange, 200, message(model, List.of(Map.of("type", "tool_use", "id", "toolu_fake_draft",
                        "name", "give_draft", "input", FakeDrafts.input(tool.path("description").asString(),
                                request.path("system").toString()))), "tool_use"));
                return;
            }
        }
        boolean offersSources = false;
        String searchTool = null;
        Map<String, Object> searchInput = Map.of("query", "checkout");
        for (JsonNode tool : request.path("tools")) {
            offersSources |= "list_sources".equals(tool.path("name").asString());
            if (tool.path("name").asString().endsWith("__search_docs")
                    || tool.path("name").asString().endsWith("__search_code")) {
                searchTool = tool.path("name").asString();
            } else if (tool.path("name").asString().endsWith("__search_deals")) {
                // A custom API's search (ADR 0027, the fake API's searchDeals).
                searchTool = tool.path("name").asString();
                searchInput = Map.of("company", "Globex");
            }
        }
        boolean firstTurn = request.path("messages").size() == 1;
        if (firstTurn && searchTool != null) {
            // An MCP server's or a custom API's search tool (ADR 0017, 0027): the fake model searches it once.
            send(exchange, 200, message(model, List.of(Map.of("type", "tool_use", "id", "toolu_fake_mcp",
                    "name", searchTool, "input", searchInput)), "tool_use"));
            return;
        }
        if (firstTurn && offersSources) {
            send(exchange, 200, message(model, List.of(Map.of("type", "tool_use", "id", "toolu_fake_1",
                    "name", "list_sources", "input", Map.of())), "tool_use"));
            return;
        }
        String text = "A short answer from the fake model.";
        send(exchange, 200, message(model, List.of(Map.of("type", "text", "text", text)), "end_turn"));
    }

    private static Map<String, Object> message(String model, List<Map<String, Object>> content, String stop) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("id", "msg_fake");
        message.put("type", "message");
        message.put("role", "assistant");
        message.put("model", model);
        message.put("content", content);
        message.put("stop_reason", stop);
        message.put("stop_sequence", null);
        message.put("usage", Map.of("input_tokens", 1200, "output_tokens", 300));
        return message;
    }

    private void send(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
