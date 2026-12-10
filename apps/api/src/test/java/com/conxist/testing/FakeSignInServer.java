package com.conxist.testing;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.json.JsonMapper;

/**
 * A stand-in for Google's sign-in on localhost (ADR 0063): an OpenID Connect provider with a page to pick who signs in
 * ({@code /authorize}), the token endpoint (client secret and PKCE checked, an RS256-signed ID token carrying the
 * nonce) and its keys ({@code /jwks}). {@link #signInAs} skips the page, for tests.
 */
public final class FakeSignInServer implements AutoCloseable {

    public static final String CLIENT_ID = "conxist-fake-sign-in";
    public static final String CLIENT_SECRET = "fake-sign-in-secret";

    /** Who can sign in here. Alex and Dana have checked addresses; Sam isn't invited; Robin's address isn't checked. */
    public static final List<Account> ACCOUNTS = List.of(
            new Account("alex-1", "alex@acme.test", "Alex Rivera", true),
            new Account("dana-1", "dana@acme.test", "Dana Kim", true),
            new Account("sam-1", "sam@northwind.test", "Sam Lee", true),
            new Account("robin-1", "robin@acme.test", "Robin Diaz", false));

    public record Account(String subject, String email, String name, boolean verified) {
    }

    private record Grant(Account account, String nonce, String challenge, String redirectUri) {
    }

    private final HttpServer server;
    private final RSAKey key;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Map<String, Grant> codes = new ConcurrentHashMap<>();
    private volatile Account next;

    public FakeSignInServer() throws IOException {
        try {
            key = new RSAKeyGenerator(2048).keyID("fake-1").generate();
        } catch (JOSEException failed) {
            throw new IllegalStateException(failed);
        }
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/authorize", this::authorize);
        server.createContext("/token", this::token);
        server.createContext("/jwks", this::jwks);
        server.start();
    }

    public URI base() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    /** The next sign-in goes straight back as this account, with no page in between. */
    public void signInAs(String email) {
        next = ACCOUNTS.stream().filter(account -> account.email().equals(email)).findFirst().orElseThrow();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void authorize(HttpExchange exchange) throws IOException {
        Map<String, String> query = form(exchange.getRequestURI().getRawQuery());
        if (!CLIENT_ID.equals(query.get("client_id")) || !"code".equals(query.get("response_type"))
                || !"S256".equals(query.get("code_challenge_method")) || query.get("redirect_uri") == null) {
            send(exchange, 400, "text/plain", "Bad sign-in request");
            return;
        }
        Account account = next;
        String chosen = query.get("as");
        if (chosen != null) {
            account = ACCOUNTS.stream().filter(a -> a.subject().equals(chosen)).findFirst().orElse(null);
        }
        if (account == null) {
            send(exchange, 200, "text/html; charset=utf-8", picker(exchange.getRequestURI().getRawQuery()));
            return;
        }
        next = null;
        String code = UUID.randomUUID().toString();
        codes.put(code, new Grant(account, query.get("nonce"), query.get("code_challenge"), query.get("redirect_uri")));
        String back = query.get("redirect_uri") + "?code=" + code + "&state=" + encode(query.getOrDefault("state", ""));
        exchange.getResponseHeaders().add("Location", back);
        send(exchange, 302, "text/plain", "");
    }

    private String picker(String rawQuery) {
        StringBuilder page = new StringBuilder("""
                <!doctype html><html lang="en"><head><meta charset="utf-8"><title>Fake sign-in</title></head>
                <body style="font-family: system-ui, sans-serif; padding: 32px"><h1>Sign in as</h1><ul>""");
        for (Account account : ACCOUNTS) {
            page.append("<li><a href=\"/authorize?").append(rawQuery.replace("\"", "%22").replace("<", "%3C")).append("&as=").append(account.subject())
                    .append("\">").append(account.name()).append(" (").append(account.email()).append(")</a></li>");
        }
        return page.append("</ul></body></html>").toString();
    }

    private void token(HttpExchange exchange) throws IOException {
        Map<String, String> body = form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        Grant grant = codes.remove(body.getOrDefault("code", ""));
        if (grant == null || !CLIENT_ID.equals(body.get("client_id")) || !CLIENT_SECRET.equals(body.get("client_secret"))
                || !grant.redirectUri().equals(body.get("redirect_uri"))
                || !grant.challenge().equals(challenge(body.getOrDefault("code_verifier", "")))) {
            send(exchange, 400, "application/json", "{\"error\":\"invalid_grant\"}");
            return;
        }
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("access_token", UUID.randomUUID().toString());
        answer.put("token_type", "Bearer");
        answer.put("expires_in", 3600);
        answer.put("scope", "openid email profile");
        answer.put("id_token", idToken(grant));
        send(exchange, 200, "application/json", json.writeValueAsString(answer));
    }

    private String idToken(Grant grant) {
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(base().toString())
                .subject(grant.account().subject())
                .audience(CLIENT_ID)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .claim("email", grant.account().email())
                .claim("email_verified", grant.account().verified())
                .claim("name", grant.account().name());
        if (grant.nonce() != null) {
            claims.claim("nonce", grant.nonce());
        }
        try {
            SignedJWT token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                    claims.build());
            token.sign(new RSASSASigner(key));
            return token.serialize();
        } catch (JOSEException failed) {
            throw new IllegalStateException(failed);
        }
    }

    private void jwks(HttpExchange exchange) throws IOException {
        send(exchange, 200, "application/json", new JWKSet(key.toPublicJWK()).toString());
    }

    private static String challenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static Map<String, String> form(String raw) {
        Map<String, String> values = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return values;
        }
        for (String pair : raw.split("&")) {
            int equals = pair.indexOf('=');
            String name = URLDecoder.decode(equals < 0 ? pair : pair.substring(0, equals), StandardCharsets.UTF_8);
            String value = equals < 0 ? "" : URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8);
            values.put(name, value);
        }
        return values;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void send(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
