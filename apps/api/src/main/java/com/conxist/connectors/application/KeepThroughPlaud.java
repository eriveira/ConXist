package com.conxist.connectors.application;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.connectors.PlaudAccess;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A meeting recorder keeps a Plaud account's meetings through the workspace's Plaud connection (ADR 0034), with that
 * connection's sign-in, so the person signs in to Plaud once. The same rules as Plaud's view: the connection plays
 * Source and allows the tool, and only Plaud's read tools are called.
 */
public final class KeepThroughPlaud implements PlaudAccess {

    private static final Logger log = LoggerFactory.getLogger(KeepThroughPlaud.class);

    private final McpServerRepository servers;
    private final McpCatalogue catalogue;
    private final McpCredentials credentials;
    private final McpGateway gateway;
    private final Clock clock;

    public KeepThroughPlaud(McpServerRepository servers, McpCatalogue catalogue, McpCredentials credentials,
            McpGateway gateway, Clock clock) {
        this.servers = servers;
        this.catalogue = catalogue;
        this.credentials = credentials;
        this.gateway = gateway;
        this.clock = clock;
    }

    @Override
    public List<PlaudConnection> connections(UUID workspaceId) {
        return servers.findAll(workspaceId).stream()
                .filter(this::isPlaud)
                .filter(server -> catalogue.plays(server, ConnectionRole.SOURCE))
                .map(server -> new PlaudConnection(server.id(), server.name(),
                        server.status() == McpServer.Status.SIGN_IN_NEEDED))
                .toList();
    }

    @Override
    public String call(UUID workspaceId, UUID connectionId, String tool, Map<String, Object> arguments) {
        if (!TOOLS.contains(tool)) {
            throw new IllegalArgumentException("not a Plaud read tool: " + tool);
        }
        McpServer server = servers.find(workspaceId, connectionId)
                .filter(this::isPlaud)
                .orElseThrow(() -> new Gone("not a Plaud connection of this workspace"));
        if (!catalogue.plays(server, ConnectionRole.SOURCE)) {
            throw new Gone("no longer a source");
        }
        if (!server.allows(tool)) {
            throw new Gone(tool + " not allowed");
        }
        McpGateway.ToolAnswer answer;
        try {
            String used = credentials.bearer(server);
            try {
                answer = gateway.call(server.address(), used, tool, arguments);
            } catch (McpGateway.SignInRefused refused) {
                answer = gateway.call(server.address(), credentials.refreshed(server, used), tool, arguments);
            }
        } catch (McpGateway.SignInRefused refused) {
            servers.markStatus(workspaceId, connectionId, McpServer.Status.SIGN_IN_NEEDED, clock.instant());
            log.info("Workspace {}: Plaud connection {} refused ConXist's sign-in while keeping meetings", workspaceId,
                    connectionId);
            throw new SignedOut("sign-in refused");
        } catch (McpGateway.Unreachable | McpGateway.NotMcp | McpGateway.AddressRefused unreachable) {
            throw new Unreachable(unreachable.getClass().getSimpleName());
        }
        if (answer.error()) {
            // Only the tool's name: an error may quote what Plaud holds.
            throw new ToolFailed(tool);
        }
        return answer.text();
    }

    private boolean isPlaud(McpServer server) {
        return catalogue.at(server.address()).filter(supported -> BrowsePlaud.VIEW.equals(supported.id())).isPresent();
    }
}
