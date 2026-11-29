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
import java.util.LinkedHashMap;
import java.util.Map;
import com.conxist.connectors.application.ObjectStore;
import com.conxist.connectors.application.ObjectStore.Failure.Reason;

/**
 * Cloudflare R2 over its S3-compatible API (ADR 0033), path-style ({@code /{bucket}/{key}}) and signed with
 * {@link SigV4} for region {@code auto}. Never follows a redirect; refuses an answer that says it is over 25 MB, the
 * size of an upload, before reading it (ConXist reads back only its own small check file).
 * The endpoint is {@code https://{account}.r2.cloudflarestorage.com}; tests point it at a fake on this computer.
 */
public final class R2ObjectStore implements ObjectStore {

    private static final String REGION = "auto";
    private static final int MAX_READ = 25 * 1024 * 1024;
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

    private HttpResponse<byte[]> send(String method, Bucket bucket, String key, byte[] content) {
        URI base = URI.create(endpoint.replace("{account}", bucket.accountId()));
        String path = (base.getRawPath() == null ? "" : stripSlash(base.getRawPath())) + "/" + bucket.name() + "/" + key;
        String encoded = SigV4.encodePath(path);
        URI address = URI.create(base.getScheme() + "://" + base.getRawAuthority() + encoded);
        String date = AMZ_DATE.format(clock.instant());
        String hash = SigV4.sha256Hex(content);
        Map<String, String> signed = new LinkedHashMap<>();
        signed.put("host", base.getRawAuthority());
        signed.put("x-amz-content-sha256", hash);
        signed.put("x-amz-date", date);
        String authorization = SigV4.authorization(method, path, signed, hash, date, REGION, bucket.accessKeyId(),
                bucket.secret());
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
        if (status == 401 || status == 403) {
            return new Failure(Reason.DENIED, "R2 refused the key. Make an API token with Object Read & Write on this bucket.");
        }
        if (status == 404 && body.contains("NoSuchBucket")) {
            return new Failure(Reason.NO_BUCKET, "R2 has no bucket by that name in this account.");
        }
        return new Failure(Reason.REFUSED, "R2 refused the request (" + status + "). Try again in a moment.");
    }

    private static String stripSlash(String path) {
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }
}
