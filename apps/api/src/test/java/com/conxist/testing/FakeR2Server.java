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
    /** A second bucket the first key can see, empty. */
    public static final String ARCHIVE = "acme-archive";
    /** A key made for {@link #BUCKET} only: it can't list buckets or reach {@link #ARCHIVE}. */
    public static final String ONE_BUCKET_KEY_ID = "fakeR2OneBucketKey01";
    public static final String ONE_BUCKET_SECRET = "fake-r2-one-bucket-secret-0123456789ab";
    private static final Map<String, String> KEYS = Map.of(ACCESS_KEY_ID, SECRET, ONE_BUCKET_KEY_ID, ONE_BUCKET_SECRET);

    private final HttpServer server;
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final Map<String, Instant> changed = new ConcurrentHashMap<>();
    private final Set<String> buckets = ConcurrentHashMap.newKeySet();

    public FakeR2Server() throws IOException {
        buckets.add(BUCKET);
        buckets.add(ARCHIVE);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        System.out.println("Fake Cloudflare R2: account " + ACCOUNT_ID + ", bucket " + BUCKET + ", Access Key ID "
                + ACCESS_KEY_ID + ", Secret Access Key " + SECRET + "; one-bucket key " + ONE_BUCKET_KEY_ID + " / "
                + ONE_BUCKET_SECRET);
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
        String keyId = signedBy(exchange, method, path, SigV4.canonicalQuery(query), body);
        if (keyId == null) {
            send(exchange, 403, "<Error><Code>SignatureDoesNotMatch</Code></Error>");
            return;
        }
        boolean oneBucket = keyId.equals(ONE_BUCKET_KEY_ID);
        String rest = path.substring(1);
        if (rest.isEmpty() && method.equals("GET")) {
            send(exchange, oneBucket ? 403 : 200, oneBucket ? "<Error><Code>AccessDenied</Code></Error>" : allBuckets());
            return;
        }
        int slash = rest.indexOf('/');
        String bucket = slash < 0 ? rest : rest.substring(0, slash);
        if (oneBucket && !bucket.equals(BUCKET)) {
            send(exchange, 403, "<Error><Code>AccessDenied</Code></Error>");
            return;
        }
        if (slash < 0 && method.equals("HEAD")) {
            exchange.sendResponseHeaders(buckets.contains(bucket) ? 200 : 404, -1);
            exchange.close();
            return;
        }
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

    /** ListBuckets: every bucket, by name. */
    private String allBuckets() {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><ListAllMyBucketsResult><Buckets>");
        new TreeSet<>(buckets).forEach(name -> xml.append("<Bucket><Name>").append(name)
                .append("</Name><CreationDate>2026-11-29T10:00:00Z</CreationDate></Bucket>"));
        return xml.append("</Buckets></ListAllMyBucketsResult>").toString();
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

    /** The key that signed this request right, or null. */
    private static String signedBy(HttpExchange exchange, String method, String path, String query, byte[] body) {
        String given = exchange.getRequestHeaders().getFirst("Authorization");
        String date = exchange.getRequestHeaders().getFirst("x-amz-date");
        String hash = exchange.getRequestHeaders().getFirst("x-amz-content-sha256");
        if (given == null || date == null || hash == null || !hash.equals(SigV4.sha256Hex(body))) {
            return null;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("host", exchange.getRequestHeaders().getFirst("Host"));
        headers.put("x-amz-content-sha256", hash);
        headers.put("x-amz-date", date);
        for (Map.Entry<String, String> key : KEYS.entrySet()) {
            if (given.contains("Credential=" + key.getKey() + "/") && given.equals(SigV4.authorization(method, path,
                    query, headers, hash, date, "auto", key.getKey(), key.getValue()))) {
                return key.getKey();
            }
        }
        return null;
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
