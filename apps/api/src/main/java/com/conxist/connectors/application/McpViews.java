package com.conxist.connectors.application;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpAuth;
import com.conxist.connectors.domain.McpServer;

/** What the app shows of MCP servers and connections. Credentials never appear here. */
public final class McpViews {

    private McpViews() {
    }

    /**
     * @param usedBy the agents that use the tool in a draft or live version; while there are any it stays allowed
     */
    public record ToolView(String name, String title, String description, boolean readOnly, boolean allowed,
            List<AgentUseView> usedBy) {
    }

    /** @param where DRAFT, LIVE or BOTH */
    public record AgentUseView(UUID agentId, String agentName, String where, boolean archived) {
    }

    /**
     * @param icon the logo to show: the one a person chose, else the one ConXist found
     * @param logo where the chosen logo came from, or null when it is the found one
     * @param view     the view Sources opens for it: a supported server's id (ADR 0030), or the code host it reads
     *                 through while it plays Repository (ADR 0065); null when it has none
     * @param roles    the roles it plays (ADR 0032), in the order SOURCE, REPOSITORY, STORAGE, TOOL
     * @param playable the roles it can play; a person gives it only these
     * @param through  the code host it reads through another address of its service, and which of its tools come
     *                 from there (ADR 0065); null when it reads none
     */
    public record ServerView(UUID id, String name, URI address, McpAuth auth, String icon, LogoView logo,
            McpServer.Status status, List<ToolView> tools, Instant addedAt, Instant checkedAt, String view,
            List<ConnectionRole> roles, List<ConnectionRole> playable, ThroughView through) {
    }

    /** A code host a connection reads through (ADR 0065): its name, and the connection's tools that come from it. */
    public record ThroughView(String name, List<String> tools) {
    }

    /**
     * A server in the Add list (ADR 0030).
     *
     * @param serverId the workspace's server at this address, when it was added already
     * @param sameService the workspace's server at another address of the same service, when it has one and none is at
     *                    this address: adding this one gives it the Repository role, and it keeps its address and
     *                    sign-in (ADR 0065)
     */
    public record SupportedView(String id, String name, String group, URI address, UUID serverId,
            SameServiceView sameService) {
    }

    /** A connection the workspace has on the same service as a supported server. */
    public record SameServiceView(UUID id, String name) {
    }

    /** @param ownServers whether a person may also add a server or an API by its address */
    public record CatalogueView(List<SupportedView> servers, boolean ownServers) {
    }

    /** A logo a person chose: the address ConXist fetched it from, once, and when. */
    public record LogoView(URI address, Instant fetchedAt) {
    }

    /**
     * @param signInUrl     where the person signs in, while {@code status} is SIGNING_IN
     * @param suggestedName the name the server gives itself, or its host
     * @param error         why it failed, while {@code status} is FAILED: sign-in-refused, unreachable, not-mcp
     */
    /** @param takesTokens whether the person may paste a token instead of signing in (ADR 0061) */
    public record ConnectionView(UUID id, UUID serverId, McpConnections.Status status, URI signInUrl, McpAuth auth,
            String suggestedName, String icon, List<ToolView> tools, String error, boolean takesTokens) {
    }

    /**
     * @param works    whether the server answered with its tools
     * @param error    why not: sign-in-needed, unreachable or not-mcp; null when it works
     * @param newTools tools the server lists now that it did not before; they start off
     */
    public record CheckView(boolean works, String error, List<String> newTools, ServerView server) {
    }
}
