package com.conxist.connectors.adapter.storage;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import com.conxist.connectors.application.ObjectStore;
import com.conxist.connectors.application.ObjectStore.Failure.Reason;

/**
 * Cloudflare R2 over its S3-compatible API (ADR 0033), path-style ({@code /{bucket}/{key}}) and signed with
 * {@link SigV4} for region {@code auto}. Never follows a redirect; refuses an answer that says it is over 25 MB, the
 * size of an upload, before reading it. Lists a folder with ListObjectsV2 (ADR 0036), its XML read with no DTD.
 * The endpoint is {@code https://{account}.r2.cloudflarestorage.com}; tests point it at a fake on this computer.
 */
public final class R2ObjectStore implements ObjectStore {

    private static final String REGION = "auto";
    private static final int MAX_READ = 25 * 1024 * 1024;
    /** The most buckets a key's list offers; R2 accounts have up to 1,000 by default. */
    private static final int MAX_BUCKETS = 1_000;
    private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);

    private final String endpoint;
    private final HttpClient http;
    private final Duration readTimeout;
    private final Clock clock;

    /** @param endpoint the address with {@code {account}} where the account id goes */
    public R2ObjectStore(String endpoint, Duration connectTimeout, Duration readTimeout, Clock clock) {
        this.endpoint = endpoint;
        this.readTimeout = readTimeout;
        this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(connectTimeout).followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public void put(Bucket bucket, String key, byte[] content) {
        HttpResponse<byte[]> response = send("PUT", bucket, key, content);
        if (response.statusCode() / 100 != 2) {
            throw failure(response);
        }
    }

    @Override
    public byte[] get(Bucket bucket, String key) {
        HttpResponse<byte[]> response = send("GET", bucket, key, new byte[0]);
        if (response.statusCode() != 200) {
            throw failure(response);
        }
        if (response.body().length > MAX_READ
                || response.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_READ) {
            throw new Failure(Reason.REFUSED, "The file in R2 is larger than ConXist reads.");
        }
        return response.body();
    }

    @Override
    public void delete(Bucket bucket, String key) {
        HttpResponse<byte[]> response = send("DELETE", bucket, key, new byte[0]);
        if (response.statusCode() / 100 != 2 && response.statusCode() != 404) {
            throw failure(response);
        }
    }

    @Override
    public boolean exists(Bucket bucket, String key) {
        HttpResponse<byte[]> response = send("HEAD", bucket, "/" + bucket.name() + "/" + key, "", new byte[0]);
        if (response.statusCode() == 404) {
            return false;
        }
        if (response.statusCode() / 100 != 2) {
            throw failure(response);
        }
        return true;
    }

    @Override
    public List<BucketInfo> buckets(Bucket key) {
        HttpResponse<byte[]> response = send("GET", key, "/", "", new byte[0]);
        if (response.statusCode() != 200) {
            throw failure(response);
        }
        Document document = xml(response.body());
        List<BucketInfo> found = new ArrayList<>();
        NodeList buckets = document.getElementsByTagName("Bucket");
        for (int i = 0; i < buckets.getLength() && found.size() < MAX_BUCKETS; i++) {
            Element bucket = (Element) buckets.item(i);
            String created = text(bucket, "CreationDate");
            Instant at;
            try {
                at = created.isEmpty() ? null : Instant.parse(created);
            } catch (RuntimeException unreadable) {
                at = null;
            }
            found.add(new BucketInfo(text(bucket, "Name"), at));
        }
        return found;
    }

    @Override
    public void reach(Bucket bucket) {
        HttpResponse<byte[]> response = send("HEAD", bucket, "/" + bucket.name(), "", new byte[0]);
        if (response.statusCode() == 404) {
            throw new Failure(Reason.NO_BUCKET, "R2 has no bucket by that name in this account.");
        }
        if (response.statusCode() / 100 != 2) {
            throw failure(response);
        }
    }

    @Override
    public Listing list(Bucket bucket, String prefix, String cursor, int max) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("list-type", "2");
        query.put("prefix", prefix);
        query.put("delimiter", "/");
        query.put("max-keys", Integer.toString(max));
        query.put("continuation-token", cursor == null || cursor.isBlank() ? null : cursor);
        HttpResponse<byte[]> response = send("GET", bucket, "/" + bucket.name(), SigV4.canonicalQuery(query), new byte[0]);
        if (response.statusCode() != 200) {
            throw failure(response);
        }
        return listing(response.body());
    }

    /** ListObjectsV2's answer: CommonPrefixes are folders, Contents are files. */
    static Listing listing(byte[] xml) {
        Document document = xml(xml);
        return listing(document);
    }

    /** An S3 answer's XML, read with no DTD or entities. */
    private static Document xml(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setNamespaceAware(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        } catch (Exception unreadable) {
            throw new Failure(Reason.REFUSED, "R2 answered with a list ConXist couldn't read. Try again in a moment.");
        }
    }

    private static Listing listing(Document document) {
        List<String> folders = new ArrayList<>();
        NodeList prefixes = document.getElementsByTagName("CommonPrefixes");
        for (int i = 0; i < prefixes.getLength(); i++) {
            folders.add(text((Element) prefixes.item(i), "Prefix"));
        }
        List<Entry> files = new ArrayList<>();
        NodeList contents = document.getElementsByTagName("Contents");
        for (int i = 0; i < contents.getLength(); i++) {
            Element content = (Element) contents.item(i);
            String modified = text(content, "LastModified");
            String size = text(content, "Size");
            try {
                files.add(new Entry(text(content, "Key"), size.isEmpty() ? 0 : Long.parseLong(size),
                        modified.isEmpty() ? null : Instant.parse(modified)));
            } catch (RuntimeException unreadable) {
                throw new Failure(Reason.REFUSED, "R2 answered with a list ConXist couldn't read. Try again in a moment.");
            }
        }
        String truncated = text(document.getDocumentElement(), "IsTruncated");
        String next = text(document.getDocumentElement(), "NextContinuationToken");
        return new Listing(folders, files, "true".equals(truncated) && !next.isEmpty() ? next : null);
    }

    private static String text(Element parent, String tag) {
        NodeList found = parent.getElementsByTagName(tag);
        return found.getLength() == 0 ? "" : found.item(0).getTextContent().strip();
    }

    private HttpResponse<byte[]> send(String method, Bucket bucket, String key, byte[] content) {
        return send(method, bucket, "/" + bucket.name() + "/" + key, "", content);
    }

    private HttpResponse<byte[]> send(String method, Bucket bucket, String objectPath, String query, byte[] content) {
        URI base = URI.create(endpoint.replace("{account}", bucket.accountId()));
        String path = (base.getRawPath() == null ? "" : stripSlash(base.getRawPath())) + objectPath;
        String encoded = SigV4.encodePath(path);
        URI address = URI.create(base.getScheme() + "://" + base.getRawAuthority() + encoded
                + (query.isEmpty() ? "" : "?" + query));
        String date = AMZ_DATE.format(clock.instant());
        String hash = SigV4.sha256Hex(content);
        Map<String, String> signed = new LinkedHashMap<>();
        signed.put("host", base.getRawAuthority());
        signed.put("x-amz-content-sha256", hash);
        signed.put("x-amz-date", date);
        String authorization = SigV4.authorization(method, path, query, signed, hash, date, REGION,
                bucket.accessKeyId(), bucket.secret());
        HttpRequest request = HttpRequest.newBuilder(address).timeout(readTimeout)
                .header("x-amz-content-sha256", hash).header("x-amz-date", date).header("Authorization", authorization)
                .method(method, content.length == 0 && !method.equals("PUT") ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(content))
                .build();
        try {
            return http.send(request, info -> info.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_READ
                    ? HttpResponse.BodySubscribers.replacing(new byte[0])
                    : HttpResponse.BodySubscribers.ofByteArray());
        } catch (IOException failure) {
            throw new Failure(Reason.UNREACHABLE, "ConXist couldn't reach Cloudflare R2. Check the Account ID and try again.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Failure(Reason.UNREACHABLE, "ConXist stopped waiting for Cloudflare R2.");
        }
    }

    /** R2's answer stays here: only its status and error code decide what the person reads. */
    private static Failure failure(HttpResponse<byte[]> response) {
        int status = response.statusCode();
        String body = new String(response.body(), 0, Math.min(response.body().length, 2_000), StandardCharsets.UTF_8);
        if (status == 401 || body.contains("InvalidAccessKeyId") || body.contains("SignatureDoesNotMatch")) {
            return new Failure(Reason.BAD_KEY, "R2 doesn't know this key. Paste the Access Key ID and Secret Access Key"
                    + " Cloudflare showed with the token, or make a new token.");
        }
        if (status == 403) {
            return new Failure(Reason.DENIED, "R2 refused the key. Make an API token with Object Read & Write on this bucket.");
        }
        if (status == 404 && body.contains("NoSuchBucket")) {
            return new Failure(Reason.NO_BUCKET, "R2 has no bucket by that name in this account.");
        }
        if (status == 404) {
            return new Failure(Reason.NO_FILE, "That file isn't in the bucket.");
        }
        return new Failure(Reason.REFUSED, "R2 refused the request (" + status + "). Try again in a moment.");
    }

    private static String stripSlash(String path) {
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }
}
