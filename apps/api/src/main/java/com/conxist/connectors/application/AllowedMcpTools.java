package com.conxist.connectors.application;

import java.util.UUID;
import com.conxist.agents.AgentMcpTools;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.platform.CurrentWorkspace;

/** Answers the agents module whether the current workspace still allows a server's or an integration's tool. */
public final class AllowedMcpTools implements AgentMcpTools {

    private final McpServerRepository servers;
    private final IntegrationRepository integrations;
    private final McpCatalogue catalogue;
    private final CurrentWorkspace workspace;

    public AllowedMcpTools(McpServerRepository servers, IntegrationRepository integrations, McpCatalogue catalogue,
            CurrentWorkspace workspace) {
        this.catalogue = catalogue;
        this.servers = servers;
        this.integrations = integrations;
        this.workspace = workspace;
    }

    /**
     * The id is an MCP server's or an integration's (ADR 0019): agents pick both the same way. A server serves agents
     * only while it plays Tool (ADR 0031).
     */
    @Override
    public boolean allowed(UUID serverId, String tool) {
        return servers.find(workspace.id(), serverId)
                .map(server -> catalogue.plays(server, ConnectionRole.TOOL) && server.allows(tool))
                .or(() -> integrations.find(workspace.id(), serverId).map(integration -> integration.allows(tool)))
                .orElse(false);
    }
}
