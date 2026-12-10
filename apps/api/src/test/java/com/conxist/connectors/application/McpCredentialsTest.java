package com.conxist.connectors.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpAuth;
import com.conxist.connectors.domain.McpServer;
import org.junit.jupiter.api.Test;

/**
 * A server's sign-in is refreshed one call at a time (ADR 0034): servers such as Plaud rotate refresh tokens, so a
 * second refresh with the same refresh token would sign the workspace out.
 */
class McpCredentialsTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final McpGateway.SignIn SIGN_IN = new McpGateway.SignIn("https://plaud.test",
            URI.create("https://plaud.test/authorize"), URI.create("https://plaud.test/token"), "client",
            URI.create("https://plaud.test/mcp"), "read");

    private final AtomicReference<McpCredential> stored = new AtomicReference<>(
            McpCredential.signedIn(SIGN_IN, new McpGateway.Tokens("at-1", "rt-1", NOW.plusSeconds(10))));
    private final AtomicInteger refreshes = new AtomicInteger();
    private final McpGateway gateway = new McpGateway() {
        public URI checked(String address) { throw new UnsupportedOperationException(); }
        public String image(URI address) { throw new UnsupportedOperationException(); }
        public String siteIcon(URI address) { throw new UnsupportedOperationException(); }
        public ServerFacts list(URI address, String bearer) { throw new UnsupportedOperationException(); }
        public Optional<SignIn> signInFor(URI address) { throw new UnsupportedOperationException(); }
        public URI authorizationUrl(SignIn signIn, String state, String verifier) { throw new UnsupportedOperationException(); }
        public Tokens exchange(SignIn signIn, String code, String verifier) { throw new UnsupportedOperationException(); }
        public ToolAnswer call(URI address, String bearer, String tool, Map<String, Object> arguments) {
            throw new UnsupportedOperationException();
        }
        /** Like Plaud: each refresh token works once. */
        public Tokens refresh(SignIn signIn, String refreshToken) {
            int number = refreshes.incrementAndGet();
            if (!refreshToken.equals("rt-" + number)) {
                throw new SignInRefused("refresh token used twice");
            }
            pause();
            return new Tokens("at-" + (number + 1), "rt-" + (number + 1), NOW.plusSeconds(3_600));
        }
    };
    private final McpServerRepository servers = new McpServerRepository() {
        public List<McpServer> findAll(UUID workspaceId) { return List.of(); }
        public Optional<McpServer> find(UUID workspaceId, UUID serverId) { return Optional.empty(); }
        public boolean insertIfNameFree(McpServer server, McpCredential credential) { return true; }
        public boolean update(McpServer server) { return true; }
        public boolean markStatus(UUID workspaceId, UUID serverId, McpServer.Status status, Instant at) { return true; }
        public boolean saveLogo(UUID workspaceId, UUID serverId, McpServer.Logo logo) { return false; }
        public boolean moveTo(McpServer server, java.net.URI from, McpCredential credential) { return false; }
        public boolean saveRoles(UUID workspaceId, UUID serverId, Set<ConnectionRole> roles) { return false; }
        public Optional<McpCredential> credential(UUID workspaceId, UUID serverId) { return Optional.of(stored.get()); }
        public void saveCredential(UUID workspaceId, UUID serverId, McpCredential credential) { stored.set(credential); }
        public boolean delete(UUID workspaceId, UUID serverId) { return false; }
    };
    private final McpCredentials credentials = new McpCredentials(servers, gateway, CLOCK);
    private final McpServer server = new McpServer(UUID.randomUUID(), UUID.randomUUID(), "Plaud",
            URI.create("https://plaud.test/mcp"), McpAuth.OAUTH, null, null, List.of(), McpServer.Status.WORKS, NOW,
            NOW, Set.of(ConnectionRole.SOURCE));

    @Test
    void two_calls_that_find_the_token_expiring_refresh_it_once_and_both_get_the_new_one() {
        CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> credentials.bearer(server));
        CompletableFuture<String> second = CompletableFuture.supplyAsync(() -> credentials.bearer(server));

        assertThat(List.of(first.join(), second.join())).containsOnly("at-2");
        assertThat(refreshes).hasValue(1);
    }

    @Test
    void a_refused_token_another_call_already_replaced_is_not_refreshed_again() {
        String fresh = credentials.bearer(server);

        assertThat(credentials.refreshed(server, "at-1")).isEqualTo(fresh);
        assertThat(refreshes).hasValue(1);
        assertThat(credentials.refreshed(server, fresh)).isEqualTo("at-3");
        assertThat(refreshes).hasValue(2);
    }

    private static void pause() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
