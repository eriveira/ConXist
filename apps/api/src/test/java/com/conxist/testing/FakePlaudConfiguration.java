package com.conxist.testing;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.function.Supplier;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * Points the API at a {@link FakePlaudServer} (Teams) and a {@link FakePlaudMcpServer} (Sign in with Plaud, which
 * approves at once) on localhost, test runs at a {@link FakeClaudeServer} and a {@link FakeOpenAiServer}, and gives it a throwaway secrets key. Used
 * by the integration tests and by {@code mvn spring-boot:test-run} (Client ID {@code demo-team} works with any key).
 * The fake Claude takes any key that starts with {@code sk-ant-fake-}; it is also this computer's key unless
 * {@code CONXIST_FAKE_COMPUTER_KEY=false}, to try Settings with no key at all; {@code CONXIST_FAKE_GITHUB_APP=false}
 * leaves out ConXist's fake GitHub App, so GitHub asks for a pasted token ({@code github_pat_fake...}, ADR 0060). The fake OpenAI takes any key that
 * starts with {@code sk-fake-} and is never this computer's key. Three fake MCP servers ({@link FakeMcpServers}) log
 * their addresses at start, and a fake custom API ({@link FakeApiServer}) takes any {@code X-Api-Key} that starts
 * with {@code nw_fake} and logs its address and its OpenAPI description's. A fake Cloudflare R2 ({@link FakeR2Server})
 * logs the account, bucket and key that work with it. A fake Google sign-in ({@link FakeSignInServer}, ADR 0063) lets
 * the person pick who signs in; Dana is invited.
 */
@TestConfiguration(proxyBeanMethods = false)
@Import(TestPersonConfiguration.class)
public class FakePlaudConfiguration {

    @Bean(destroyMethod = "close")
    FakePlaudServer fakePlaud() throws IOException {
        return FakePlaudServer.demo();
    }

    @Bean(destroyMethod = "close")
    FakePlaudMcpServer fakePlaudMcp() throws IOException {
        return FakePlaudMcpServer.demo();
    }

    @Bean(destroyMethod = "close")
    FakeClaudeServer fakeClaude() throws IOException {
        return new FakeClaudeServer();
    }

    @Bean(destroyMethod = "close")
    FakeOpenAiServer fakeOpenAi() throws IOException {
        return new FakeOpenAiServer();
    }

    /** Outside MCP servers to add in Settings › MCPs: one with its own sign-in, one that takes a token, one public. */
    @Bean(destroyMethod = "close")
    FakeMcpServers fakeMcpServers() throws IOException {
        return FakeMcpServers.start();
    }

    /** A custom API for Settings › Integrations (ADR 0027): any X-Api-Key that starts with nw_fake. */
    @Bean(destroyMethod = "close")
    FakeApiServer fakeApi() throws IOException {
        return new FakeApiServer();
    }

    /** Cloudflare R2 for Settings › Connections' storage (ADR 0033): one bucket, one key, logged at start. */
    @Bean(destroyMethod = "close")
    FakeR2Server fakeR2() throws IOException {
        return new FakeR2Server();
    }

    /** GitHub, signed in through a fake of ConXist's GitHub App (ADR 0055): two repositories, logged at start. */
    @Bean(destroyMethod = "close")
    FakeGitHubServer fakeGitHub() throws IOException {
        FakeGitHubServer github = new FakeGitHubServer();
        LoggerFactory.getLogger(FakeGitHubServer.class).info(
                "Fake GitHub: MCP {}, app {} with repositories acme/web-app and acme/api", github.mcpUrl(),
                FakeGitHubServer.APP_SLUG);
        return github;
    }

    /** Bitbucket through a fake of Atlassian's MCP server (ADR 0057): workspace acme, two repositories. */
    @Bean(destroyMethod = "close")
    FakeAtlassianServer fakeAtlassian() throws IOException {
        FakeAtlassianServer atlassian = new FakeAtlassianServer();
        LoggerFactory.getLogger(FakeAtlassianServer.class).info(
                "Fake Atlassian: MCP {} with Bitbucket repositories acme/web-app and acme/api", atlassian.mcpUrl());
        return atlassian;
    }

    @Bean(destroyMethod = "close")
    FakeSignInServer fakeSignIn() throws IOException {
        FakeSignInServer signIn = new FakeSignInServer();
        LoggerFactory.getLogger(FakeSignInServer.class).info(
                "Fake Google sign-in on {}: pick Alex or Dana (invited), Sam (not invited) or Robin (unchecked email)",
                signIn.base());
        return signIn;
    }

    @Bean
    DynamicPropertyRegistrar fakePlaudProperties(FakePlaudServer fake, FakePlaudMcpServer mcp,
            FakeClaudeServer claude, FakeOpenAiServer openAi, FakeR2Server r2, FakeGitHubServer github,
            FakeAtlassianServer atlassian, FakeSignInServer signIn, Environment environment) {
        // ConXist's own GitHub App is set unless a test (conxist.testing.github-app=false) or a person
        // (CONXIST_FAKE_GITHUB_APP=false) leaves it out; GitHub then asks for a pasted token (ADR 0060).
        Supplier<Boolean> app = () -> !"false".equals(System.getenv("CONXIST_FAKE_GITHUB_APP"))
                && environment.getProperty("conxist.testing.github-app", Boolean.class, true);
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        String secretsKey = Base64.getEncoder().encodeToString(key);
        return registry -> {
            registry.add("conxist.plaud.api-base-url", () -> fake.apiBase().toString());
            registry.add("conxist.plaud.token-url", () -> fake.tokenUrl().toString());
            registry.add("conxist.plaud.token-audience", () -> FakePlaudServer.AUDIENCE);
            registry.add("conxist.plaud.account.mcp-url", () -> mcp.mcpUrl().toString());
            registry.add("conxist.secrets.encryption-key", () -> secretsKey);
            registry.add("conxist.runs.anthropic-base-url", () -> claude.baseUrl().toString());
            registry.add("conxist.runs.anthropic-api-key",
                    () -> "false".equals(System.getenv("CONXIST_FAKE_COMPUTER_KEY")) ? "" : FakeClaudeServer.KEY);
            // OpenAI has no key on this computer, so a workspace connects its own (any key that starts with sk-fake-).
            registry.add("conxist.runs.openai-base-url", () -> openAi.baseUrl().toString());
            registry.add("conxist.runs.openai-api-key", () -> "");
            // The fake MCP servers run on this computer, over plain http.
            registry.add("conxist.connectors.allow-loopback", () -> "true");
            registry.add("conxist.connectors.favicon-service", () -> "false");
            // Plaud is the server ConXist supports first (ADR 0030): here, the fake one.
            registry.add("conxist.connectors.plaud-address", () -> mcp.mcpUrl().toString());
            registry.add("conxist.connectors.r2-endpoint", r2::endpoint);
            registry.add("conxist.connectors.github.address", () -> github.mcpUrl().toString());
            registry.add("conxist.connectors.github.sign-in", () -> github.base().toString());
            registry.add("conxist.connectors.github.api", () -> github.api().toString());
            registry.add("conxist.connectors.github.client-id", () -> app.get() ? FakeGitHubServer.CLIENT_ID : "");
            registry.add("conxist.connectors.github.client-secret",
                    () -> app.get() ? FakeGitHubServer.CLIENT_SECRET : "");
            registry.add("conxist.connectors.github.app-slug", () -> app.get() ? FakeGitHubServer.APP_SLUG : "");
            registry.add("conxist.connectors.bitbucket-address", () -> atlassian.mcpUrl().toString());
            // "Continue with Google" signs in on the fake (ADR 0063); Alex, the first, owns what's there, Dana is invited.
            registry.add("conxist.sign-in.google.client-id", () -> FakeSignInServer.CLIENT_ID);
            registry.add("conxist.sign-in.google.client-secret", () -> FakeSignInServer.CLIENT_SECRET);
            registry.add("conxist.sign-in.google.authorization-uri", () -> signIn.base() + "/authorize");
            registry.add("conxist.sign-in.google.token-uri", () -> signIn.base() + "/token");
            registry.add("conxist.sign-in.google.jwk-set-uri", () -> signIn.base() + "/jwks");
            registry.add("conxist.sign-in.google.issuer", () -> signIn.base().toString());
            registry.add("conxist.sign-in.invited", () -> "dana@acme.test");
            // Tests and mvn spring-boot:test-run sign in through the fake Google; CONXIST_SIGN_IN=false tries it off.
            registry.add("conxist.sign-in.enabled", () -> System.getenv().getOrDefault("CONXIST_SIGN_IN", "true"));
        };
    }
}
