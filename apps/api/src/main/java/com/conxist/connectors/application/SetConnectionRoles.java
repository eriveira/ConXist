package com.conxist.connectors.application;

import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.InvalidMcp;
import com.conxist.connectors.domain.McpServer;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gives a connection its roles (ADR 0032), from Settings › Connections: by dragging its card into a column or with its
 * Roles button. Only roles the service can play; at least one; and it stays a tool while agents use its tools. A
 * connection that reads a code host through it and stops playing Repository no longer lists that host's tools, unless
 * agents use one (ADR 0065).
 */
public final class SetConnectionRoles {

    private static final Logger log = LoggerFactory.getLogger(SetConnectionRoles.class);

    private final McpServerRepository servers;
    private final McpServerViews views;
    private final McpCatalogue catalogue;
    private final CurrentWorkspace workspace;

    public SetConnectionRoles(McpServerRepository servers, McpServerViews views, McpCatalogue catalogue,
            CurrentWorkspace workspace) {
        this.servers = servers;
        this.views = views;
        this.catalogue = catalogue;
        this.workspace = workspace;
    }

    public McpViews.ServerView set(UUID serverId, Set<ConnectionRole> roles) {
        McpServer server = load(serverId);
        McpServer changed = server.withRoles(roles);
        Set<ConnectionRole> playable = catalogue.playable(server);
        if (!playable.containsAll(roles)) {
            throw new InvalidMcp("role-not-playable", server.name() + " can't play that role.");
        }
        if (!roles.contains(ConnectionRole.TOOL) && catalogue.roles(server).contains(ConnectionRole.TOOL)) {
            Set<String> agents = views.usesOf(serverId).stream().map(use -> use.agentName())
                    .collect(Collectors.toCollection(TreeSet::new));
            if (!agents.isEmpty()) {
                throw new Conflict("mcp.tool-role-in-use", "Agents use " + server.name() + "'s tools. Remove them from "
                        + String.join(", ", agents) + " first.");
            }
        }
        Set<String> through = catalogue.toolsThrough(server);
        boolean leaves = !roles.contains(ConnectionRole.REPOSITORY) && !through.isEmpty();
        if (leaves) {
            Set<String> agents = views.usesOf(serverId).stream().filter(use -> through.contains(use.tool()))
                    .map(use -> use.agentName()).collect(Collectors.toCollection(TreeSet::new));
            if (!agents.isEmpty()) {
                throw new Conflict("mcp.repository-tools-in-use", "Agents use " + server.name()
                        + "'s repository tools. Remove them from " + String.join(", ", agents) + " first.");
            }
            changed = changed.without(through);
        }
        boolean saved = leaves ? servers.saveWithRoles(changed, null)
                : servers.saveRoles(server.workspaceId(), serverId, changed.roles());
        if (!saved) {
            throw gone();
        }
        log.info("Workspace {} gave MCP server {} the roles {}", server.workspaceId(), serverId,
                roles.stream().sorted().toList());
        return views.server(changed);
    }

    private McpServer load(UUID serverId) {
        return servers.find(workspace.id(), serverId).orElseThrow(SetConnectionRoles::gone);
    }

    private static NotFound gone() {
        return new NotFound("mcp.not-found", "This MCP server is no longer in this workspace.");
    }
}
