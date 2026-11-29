package com.conxist.testing;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.net.URLDecoder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import com.conxist.connectors.adapter.storage.SigV4;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A stand-in Cloudflare R2 on localhost (ADR 0033) for {@code mvn spring-boot:test-run} and tests: path-style
 * {@code /{bucket}/{key}}, with PUT, GET, HEAD and DELETE, and ListObjectsV2 on {@code /{bucket}} (ADR 0036). It checks each request's SigV4 signature for the one key it knows,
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
    private final Map<String, Instant> changed = new ConcurrentHashMap<>();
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

    /** Puts an object as someone outside ConXist would, keyed {@code key} in {@link #BUCKET}. */
    public void put(String key, byte[] content) {
        objects.put(BUCKET + "/" + key, content);
        changed.put(BUCKET + "/" + key, Instant.now());
    }

    /** Forgets every object. */
    public void clear() {
        objects.clear();
        changed.clear();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        Map<String, String> query = query(exchange.getRequestURI().getRawQuery());
        byte[] body = exchange.getRequestBody().readAllBytes();
        if (!signedRight(exchange, method, path, SigV4.canonicalQuery(query), body)) {
            send(exchange, 403, "<Error><Code>SignatureDoesNotMatch</Code></Error>");
            return;
        }
        String rest = path.substring(1);
        int slash = rest.indexOf('/');
        String bucket = slash < 0 ? rest : rest.substring(0, slash);
        if (buckets.contains(bucket) && (slash < 0 || slash == rest.length() - 1) && method.equals("GET")
                && "2".equals(query.get("list-type"))) {
            send(exchange, 200, list(bucket, query));
            return;
        }
        if (!buckets.contains(bucket) || slash < 0) {
            send(exchange, 404, "<Error><Code>NoSuchBucket</Code></Error>");
            return;
        }
        switch (method) {
            case "PUT" -> {
                objects.put(rest, body);
                changed.put(rest, Instant.now());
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
            case "HEAD" -> {
                byte[] found = objects.get(rest);
                exchange.getResponseHeaders().set("Content-Length", Long.toString(found == null ? 0 : found.length));
                exchange.sendResponseHeaders(found == null ? 404 : 200, -1);
                exchange.close();
            }
            case "DELETE" -> {
                objects.remove(rest);
                changed.remove(rest);
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            }
            default -> send(exchange, 405, "");
        }
    }

    /** ListObjectsV2 with a delimiter of {@code /}: folders right under the prefix, then files, by key. */
    private String list(String bucket, Map<String, String> query) {
        String prefix = query.getOrDefault("prefix", "");
        int max = Integer.parseInt(query.getOrDefault("max-keys", "1000"));
        String after = query.get("continuation-token");
        TreeSet<String> keys = new TreeSet<>();
        objects.keySet().stream().filter(key -> key.startsWith(bucket + "/"))
                .map(key -> key.substring(bucket.length() + 1)).filter(key -> key.startsWith(prefix)).forEach(keys::add);
        TreeMap<String, Boolean> entries = new TreeMap<>(); // key or common prefix -> is a folder
        for (String key : keys) {
            int slash = key.indexOf('/', prefix.length());
            if (slash >= 0) {
                entries.put(key.substring(0, slash + 1), true);
            } else {
                entries.put(key, false);
            }
        }
        List<Map.Entry<String, Boolean>> page = new ArrayList<>();
        String next = null;
        for (Map.Entry<String, Boolean> entry : (after == null ? entries : entries.tailMap(after, false)).entrySet()) {
            if (page.size() == max) {
                next = page.get(page.size() - 1).getKey();
                break;
            }
            page.add(entry);
        }
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><ListBucketResult><Name>")
                .append(bucket).append("</Name><IsTruncated>").append(next != null).append("</IsTruncated>");
        if (next != null) {
            xml.append("<NextContinuationToken>").append(escape(next)).append("</NextContinuationToken>");
        }
        for (Map.Entry<String, Boolean> entry : page) {
            if (entry.getValue()) {
                xml.append("<CommonPrefixes><Prefix>").append(escape(entry.getKey())).append("</Prefix></CommonPrefixes>");
            } else {
                String key = bucket + "/" + entry.getKey();
                xml.append("<Contents><Key>").append(escape(entry.getKey())).append("</Key><LastModified>")
                        .append(changed.getOrDefault(key, Instant.EPOCH)).append("</LastModified><Size>")
                        .append(objects.get(key).length).append("</Size></Contents>");
            }
        }
        return xml.append("</ListBucketResult>").toString();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> query = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return query;
        }
        for (String pair : raw.split("&")) {
            int equals = pair.indexOf('=');
            String name = URLDecoder.decode(equals < 0 ? pair : pair.substring(0, equals), StandardCharsets.UTF_8);
            String value = equals < 0 ? "" : URLDecoder.decode(pair.substring(equals + 1).replace("+", "%2B"),
                    StandardCharsets.UTF_8);
            query.put(name, value);
        }
        return query;
    }

    private static boolean signedRight(HttpExchange exchange, String method, String path, String query, byte[] body) {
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
        return given.equals(SigV4.authorization(method, path, query, headers, hash, date, "auto", ACCESS_KEY_ID, SECRET));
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
