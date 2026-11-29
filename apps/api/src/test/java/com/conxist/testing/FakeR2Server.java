package com.conxist.testing;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import com.conxist.connectors.adapter.storage.SigV4;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A stand-in Cloudflare R2 on localhost (ADR 0033) for {@code mvn spring-boot:test-run} and tests: path-style
 * {@code /{bucket}/{key}}, with PUT, GET and DELETE. It checks each request's SigV4 signature for the one key it knows,
 * {@link #ACCESS_KEY_ID} with {@link #SECRET}, and has one bucket, {@link #BUCKET}; any account id works. Objects live
 * in memory, for tests to read.
 */
public final class FakeR2Server implements AutoCloseable {

    public static final String ACCOUNT_ID = "0123456789abcdef0123456789abcdef";
    public static final String BUCKET = "acme-conxist";
    public static final String ACCESS_KEY_ID = "fakeR2AccessKeyId0001";
    public static final String SECRET = "fake-r2-secret-0123456789abcdefc204";

    private final HttpServer server;
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final Set<String> buckets = ConcurrentHashMap.newKeySet();

    public FakeR2Server() throws IOException {
        buckets.add(BUCKET);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        System.out.println("Fake Cloudflare R2: account " + ACCOUNT_ID + ", bucket " + BUCKET + ", Access Key ID "
                + ACCESS_KEY_ID + ", Secret Access Key " + SECRET);
    }

    /** The endpoint to configure, without the account in it. */
    public String endpoint() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Every object, keyed {@code bucket/key}. */
    public Map<String, byte[]> objects() {
        return Map.copyOf(objects);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        byte[] body = exchange.getRequestBody().readAllBytes();
        if (!signedRight(exchange, method, path, body)) {
            send(exchange, 403, "<Error><Code>SignatureDoesNotMatch</Code></Error>");
            return;
        }
        String rest = path.substring(1);
        int slash = rest.indexOf('/');
        String bucket = slash < 0 ? rest : rest.substring(0, slash);
        if (!buckets.contains(bucket) || slash < 0) {
            send(exchange, 404, "<Error><Code>NoSuchBucket</Code></Error>");
            return;
        }
        switch (method) {
            case "PUT" -> {
                objects.put(rest, body);
                send(exchange, 200, "");
            }
            case "GET" -> {
                byte[] found = objects.get(rest);
                if (found == null) {
                    send(exchange, 404, "<Error><Code>NoSuchKey</Code></Error>");
                } else {
                    exchange.sendResponseHeaders(200, found.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(found);
                    }
                }
            }
            case "DELETE" -> {
                objects.remove(rest);
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            }
            default -> send(exchange, 405, "");
        }
    }

    private static boolean signedRight(HttpExchange exchange, String method, String path, byte[] body) {
        String given = exchange.getRequestHeaders().getFirst("Authorization");
        String date = exchange.getRequestHeaders().getFirst("x-amz-date");
        String hash = exchange.getRequestHeaders().getFirst("x-amz-content-sha256");
        if (given == null || date == null || hash == null || !hash.equals(SigV4.sha256Hex(body))
                || !given.contains("Credential=" + ACCESS_KEY_ID + "/")) {
            return false;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("host", exchange.getRequestHeaders().getFirst("Host"));
        headers.put("x-amz-content-sha256", hash);
        headers.put("x-amz-date", date);
        return given.equals(SigV4.authorization(method, path, headers, hash, date, "auto", ACCESS_KEY_ID, SECRET));
    }

    private static void send(HttpExchange exchange, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
