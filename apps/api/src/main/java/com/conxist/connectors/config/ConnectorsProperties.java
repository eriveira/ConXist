package com.conxist.connectors.config;

import java.net.URI;
import java.time.Duration;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How ConXist calls outside MCP servers (ADR 0017) and custom APIs (ADR 0027).
 *
 * @param redirectUri   where a server's sign-in page sends the person back: this API's callback, on this machine
 * @param allowLoopback lets plain http on this computer through; only tests and the local fake turn it on
 * @param faviconService asks a public favicon service, with the host name only, for a server whose site has no icon
 * @param plaudAddress  Plaud's MCP server, the first server ConXist supports with its own view (ADR 0030)
 * @param ownServers    lets a person add any MCP server or API by its address (ADR 0017, ADR 0027); off since ADR 0030
 * @param r2Endpoint    Cloudflare R2's address, with {@code {account}} for the account id (ADR 0033)
 * @param github        GitHub, through ConXist's own GitHub App (ADR 0055)
 * @param bitbucketAddress Atlassian's MCP server, listing every tool by name ({@code ?tools=all}), for Bitbucket Cloud
 *                      (ADR 0057); each person signs in to their own Atlassian organization
 */
@Validated
@ConfigurationProperties("conxist.connectors")
public record ConnectorsProperties(
        @NotNull URI redirectUri,
        boolean allowLoopback,
        boolean faviconService,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout,
        @NotNull URI plaudAddress,
        boolean ownServers,
        @NotNull String r2Endpoint,
        @NotNull @Valid GitHub github,
        @NotNull URI bitbucketAddress) {

    /**
     * GitHub's MCP server and, when it is set, ConXist's own GitHub App, which people sign in with (ADR 0055). GitHub is
     * always offered: without the app, people paste a fine-grained token (ADR 0060).
     *
     * @param address      GitHub's MCP server
     * @param signIn       where GitHub's sign-in pages are ({@code https://github.com})
     * @param api          GitHub's REST API, which lists the repositories the app or the token was given
     * @param appSlug      the app's name in its GitHub address, for "Choose repositories on GitHub"
     */
    public record GitHub(@NotNull URI address, @NotNull URI signIn, @NotNull URI api, String clientId,
            String clientSecret, String appSlug) {

        /** GitHub's sign-in pages for an app, under {@code signIn}. */
        public URI authorizationEndpoint() {
            return signIn.resolve("/login/oauth/authorize");
        }

        public URI tokenEndpoint() {
            return signIn.resolve("/login/oauth/access_token");
        }

        /** Where a person picks which repositories the app may read. */
        public URI chooseRepositories() {
            return signIn.resolve("/apps/" + appSlug.strip() + "/installations/new");
        }

        /** Where a person makes a fine-grained token and changes the repositories it reads (ADR 0060). */
        public URI tokens() {
            return signIn.resolve("/settings/personal-access-tokens");
        }

        /** Never prints the secret. */
        @Override
        public String toString() {
            return "GitHub[address=" + address + ", clientId=" + clientId + ", clientSecret=***, appSlug=" + appSlug
                    + "]";
        }

        public boolean configured() {
            return clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank()
                    && appSlug != null && !appSlug.isBlank();
        }
    }
}
