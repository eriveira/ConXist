package com.conxist.connectors.adapter.storage;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * AWS Signature Version 4 for S3-compatible object storage, such as Cloudflare R2 (region {@code auto}). Signs one
 * request with an access key: the method, the path, its query (already in canonical form), the given headers and the payload's hash. Small on
 * purpose, so ConXist needs no cloud SDK; checked against AWS's published example in its test.
 */
public final class SigV4 {

    public static final String ALGORITHM = "AWS4-HMAC-SHA256";
    private static final HexFormat HEX = HexFormat.of();

    private SigV4() {
    }

    /**
     * The Authorization header's value.
     *
     * @param headers every header to sign, {@code host}, {@code x-amz-date} and {@code x-amz-content-sha256} among
     *                them; names in any case
     * @param amzDate the request's time as {@code yyyyMMdd'T'HHmmss'Z'}, the same as its {@code x-amz-date}
     */
    public static String authorization(String method, String path, Map<String, String> headers, String payloadHash,
            String amzDate, String region, String accessKeyId, String secret) {
        return authorization(method, path, "", headers, payloadHash, amzDate, region, accessKeyId, secret);
    }

    /** The same, for a request with a query; {@code query} is what {@link #canonicalQuery} gives. */
    public static String authorization(String method, String path, String query, Map<String, String> headers,
            String payloadHash, String amzDate, String region, String accessKeyId, String secret) {
        TreeMap<String, String> signed = new TreeMap<>();
        headers.forEach((name, value) -> signed.put(name.toLowerCase(java.util.Locale.ROOT), value.trim()));
        String names = String.join(";", signed.keySet());
        String canonical = method + "\n" + encodePath(path) + "\n" + query + "\n"
                + signed.entrySet().stream().map(each -> each.getKey() + ":" + each.getValue() + "\n")
                        .collect(Collectors.joining())
                + "\n" + names + "\n" + payloadHash;
        String day = amzDate.substring(0, 8);
        String scope = day + "/" + region + "/s3/aws4_request";
        String toSign = ALGORITHM + "\n" + amzDate + "\n" + scope + "\n" + sha256Hex(canonical.getBytes(StandardCharsets.UTF_8));
        byte[] key = hmac(("AWS4" + secret).getBytes(StandardCharsets.UTF_8), day);
        key = hmac(key, region);
        key = hmac(key, "s3");
        key = hmac(key, "aws4_request");
        String signature = HEX.formatHex(hmac(key, toSign));
        return ALGORITHM + " Credential=" + accessKeyId + "/" + scope + ", SignedHeaders=" + names
                + ", Signature=" + signature;
    }

    public static String sha256Hex(byte[] content) {
        try {
            return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * A query in the form SigV4 signs and S3 reads: names sorted, each name and value encoded as RFC 3986 says
     * ({@code /} too), joined with {@code &}. A null value is left out.
     */
    public static String canonicalQuery(Map<String, String> parameters) {
        return new TreeMap<>(parameters).entrySet().stream().filter(each -> each.getValue() != null)
                .map(each -> encode(each.getKey(), false) + "=" + encode(each.getValue(), false))
                .collect(Collectors.joining("&"));
    }

    /** Each path segment encoded as S3 expects (RFC 3986 unreserved characters kept), the slashes kept. */
    static String encodePath(String path) {
        return encode(path, true);
    }

    private static String encode(String text, boolean keepSlash) {
        StringBuilder out = new StringBuilder();
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (b & 0xff);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~' || (keepSlash && c == '/')) {
                out.append(c);
            } else {
                out.append('%').append(String.format("%02X", b & 0xff));
            }
        }
        return out.toString();
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
