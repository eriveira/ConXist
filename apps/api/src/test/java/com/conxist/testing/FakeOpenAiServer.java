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
 * A stand-in for OpenAI's Chat Completions and Models APIs on localhost, so the real OpenAI adapter can be tried without
 * a key or a bill. Like {@link FakeClaudeServer}: the first turn that offers {@code list_sources} asks for it, then the
 * answer is a line of text. The model list mixes chat models with image, audio
 * and embedding models, as OpenAI's does. Every chat request body is kept for tests to read.
 */
public final class FakeOpenAiServer implements AutoCloseable {

    /** The key the fake accepts; any other gets a 401, as OpenAI would. */
    public static final String KEY = "fake-openai-key";
    /** Keys that start with this are accepted too, so a person trying the dev app can paste one of their own making. */
    public static final String ANY_KEY_PREFIX = "sk-fake-";

    /** What the fake lists, oldest first, as OpenAI does not sort it: ids and when each was made. */
    public static final List<Map<String, Object>> MODELS = List.of(
            Map.of("id", "gpt-4.1", "created", 1744316542L),
            Map.of("id", "text-embedding-3-large", "created", 1705953180L),
            Map.of("id", "gpt-5.2", "created", 1790000000L),
            Map.of("id", "gpt-image-1", "created", 1745517030L),
            Map.of("id", "gpt-5.2-mini", "created", 1790000001L),
            Map.of("id", "gpt-4o-mini-tts", "created", 1742403959L),
            Map.of("id", "whisper-1", "created", 1677532384L),
            Map.of("id", "gpt-5-nano", "created", 1754426303L));

    private final HttpServer server;
    private final JsonMapper json = JsonMapper.builder().build();
    private final List<JsonNode> requests = Collections.synchronizedList(new ArrayList<>());
    private final java.util.concurrent.atomic.AtomicInteger embedded = new java.util.concurrent.atomic.AtomicInteger();
    private volatile int embeddingsFailStatus;
    private volatile boolean declining;
    private volatile int failStatus;
    private volatile java.time.Duration wait;
    private volatile String finishWith;
    private volatile boolean badArguments;
    private volatile boolean noChoices;

    public FakeOpenAiServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", this::completions);
        server.createContext("/v1/models", this::models);
        server.createContext("/v1/embeddings", this::embeddings);
        server.start();
    }

    /** The address the SDK takes, with {@code /v1}. */
    public URI baseUrl() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
    }

    public List<JsonNode> requests() {
        return List.copyOf(requests);
    }

    /** From now on every answer is a refusal, as when a model declines. */
    public void decline() {
        declining = true;
    }

    /** From now on every chat answer is this HTTP error, such as 429 or 503. */
    public void failWith(int status) {
        failStatus = status;
    }

    /** From now on every chat answer waits this long first, to try a time limit. */
    public void slow(java.time.Duration wait) {
        this.wait = wait;
    }

    /** From now on every plain answer ends with this finish reason, such as {@code length}. */
    public void finishWith(String reason) {
        finishWith = reason;
    }

    /** From now on a tool call carries arguments that are not JSON. */
    public void badArguments() {
        badArguments = true;
    }

    /** From now on an answer has no choices at all. */
    public void noChoices() {
        noChoices = true;
    }

    /** How many texts the fake has embedded so far. */
    public int embedded() {
        return embedded.get();
    }

    /** From now on every embeddings answer is this HTTP error, such as 429; 0 answers again. */
    public void failEmbeddingsWith(int status) {
        embeddingsFailStatus = status;
    }

    /**
     * The fake's vector for a text: each word counts in one of the dimensions its hash picks, then the vector is made
     * one long. Texts that share words come out close, which is all a search test needs.
     */
    public static float[] vectorOf(String text, int dimensions) {
        float[] vector = new float[dimensions];
        for (String word : text.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isEmpty()) {
                vector[Math.floorMod(word.hashCode(), dimensions)] += 1;
            }
        }
        double length = 0;
        for (float value : vector) {
            length += value * value;
        }
        if (length == 0) {
            vector[0] = 1;
            return vector;
        }
        for (int i = 0; i < dimensions; i++) {
            vector[i] = (float) (vector[i] / Math.sqrt(length));
        }
        return vector;
    }

    private void embeddings(HttpExchange exchange) throws IOException {
        if (!accepted(exchange)) {
            refuse(exchange);
            return;
        }
        if (embeddingsFailStatus != 0) {
            send(exchange, embeddingsFailStatus, Map.of("error", Map.of("message", "The fake is failing on purpose.",
                    "type", "server_error")));
            return;
        }
        JsonNode request = json.readTree(exchange.getRequestBody().readAllBytes());
        int dimensions = request.path("dimensions").asInt(1536);
        boolean base64 = "base64".equals(request.path("encoding_format").asString(""));
        List<String> texts = new ArrayList<>();
        if (request.path("input").isArray()) {
            request.path("input").forEach(item -> texts.add(item.asString()));
        } else {
            texts.add(request.path("input").asString());
        }
        List<Map<String, Object>> data = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            float[] vector = vectorOf(texts.get(i), dimensions);
            Object embedding;
            if (base64) {
                java.nio.ByteBuffer bytes = java.nio.ByteBuffer.allocate(dimensions * 4)
                        .order(java.nio.ByteOrder.LITTLE_ENDIAN);
                for (float value : vector) {
                    bytes.putFloat(value);
                }
                embedding = java.util.Base64.getEncoder().encodeToString(bytes.array());
            } else {
                List<Float> values = new ArrayList<>(dimensions);
                for (float value : vector) {
                    values.add(value);
                }
                embedding = values;
            }
            data.add(Map.of("object", "embedding", "index", i, "embedding", embedding));
        }
        embedded.addAndGet(texts.size());
        send(exchange, 200, Map.of("object", "list", "data", data, "model", request.path("model").asString(),
                "usage", Map.of("prompt_tokens", 10 * texts.size(), "total_tokens", 10 * texts.size())));
    }

    private static boolean accepted(HttpExchange exchange) {
        String bearer = exchange.getRequestHeaders().getFirst("Authorization");
        String sent = bearer != null && bearer.startsWith("Bearer ") ? bearer.substring(7) : "";
        return KEY.equals(sent) || sent.startsWith(ANY_KEY_PREFIX);
    }

    private void refuse(HttpExchange exchange) throws IOException {
        send(exchange, 401, Map.of("error", Map.of("message", "Incorrect API key provided.",
                "type", "invalid_request_error", "code", "invalid_api_key")));
    }

    private void models(HttpExchange exchange) throws IOException {
        if (!accepted(exchange)) {
            refuse(exchange);
            return;
        }
        List<Map<String, Object>> data = MODELS.stream().map(model -> Map.<String, Object>of("id", model.get("id"),
                "object", "model", "created", model.get("created"), "owned_by", "system")).toList();
        send(exchange, 200, Map.of("object", "list", "data", data));
    }

    private void completions(HttpExchange exchange) throws IOException {
        if (!accepted(exchange)) {
            refuse(exchange);
            return;
        }
        JsonNode request = json.readTree(exchange.getRequestBody().readAllBytes());
        requests.add(request);
        String model = request.path("model").asString();
        if (wait != null) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        if (failStatus != 0) {
            send(exchange, failStatus, Map.of("error", Map.of("message", "Try later.", "type", "server_error")));
            return;
        }
        if (noChoices) {
            Map<String, Object> empty = completion(model, message("x", null, List.of()), "stop");
            empty.put("choices", List.of());
            send(exchange, 200, empty);
            return;
        }
        if (declining) {
            send(exchange, 200, completion(model, message(null, "I can't help with that.", List.of()), "stop"));
            return;
        }
        for (JsonNode tool : request.path("tools")) {
            if ("give_draft".equals(tool.path("function").path("name").asString())) {
                // Tuga drafting (ADR 0029): the fake model answers with a fixed draft through the draft tool.
                String arguments = json.writeValueAsString(FakeDrafts.input(
                        tool.path("function").path("description").asString()));
                send(exchange, 200, completion(model, message(null, null, List.of(Map.of("id", "call_fake_draft",
                        "type", "function", "function", Map.of("name", "give_draft", "arguments", arguments)))),
                        "tool_calls"));
                return;
            }
        }
        boolean offersSources = false;
        for (JsonNode tool : request.path("tools")) {
            offersSources |= "list_sources".equals(tool.path("function").path("name").asString());
        }
        boolean firstTurn = request.path("messages").size() == 2; // the system message and the first one
        if (firstTurn && offersSources) {
            send(exchange, 200, completion(model, message(null, null, List.of(Map.of("id", "call_fake_1",
                    "type", "function", "function", Map.of("name", "list_sources", "arguments", badArguments ? "{not json" : "{}")))),
                    "tool_calls"));
            return;
        }
        String text = "A short answer from the fake model.";
        send(exchange, 200, completion(model, message(text, null, List.of()), finishWith == null ? "stop" : finishWith));
    }

    private static Map<String, Object> message(String content, String refusal, List<Map<String, Object>> calls) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", content);
        message.put("refusal", refusal);
        if (!calls.isEmpty()) {
            message.put("tool_calls", calls);
        }
        return message;
    }

    private static Map<String, Object> completion(String model, Map<String, Object> message, String finish) {
        Map<String, Object> completion = new LinkedHashMap<>();
        completion.put("id", "chatcmpl-fake");
        completion.put("object", "chat.completion");
        completion.put("created", 1790000000L);
        completion.put("model", model);
        completion.put("choices", List.of(Map.of("index", 0, "message", message, "finish_reason", finish)));
        completion.put("usage", Map.of("prompt_tokens", 1100, "completion_tokens", 250, "total_tokens", 1350));
        return completion;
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
