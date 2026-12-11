package com.conxist.connectors.application;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import com.conxist.agents.AgentBriefs;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;
import com.conxist.connectors.domain.McpTool;

/** Builds what the app shows, with the agents that use each tool. */
public final class McpServerViews {

    private final AgentBriefs agents;
    private final McpCatalogue catalogue;

    public McpServerViews(AgentBriefs agents, McpCatalogue catalogue) {
        this.agents = agents;
        this.catalogue = catalogue;
    }

    /**
     * The supported servers, each with the workspace's server at its address when it was added (or one that reads it
     * through another address of its service, ADR 0065), else one on another address of the same service that isn't
     * another supported server's.
     */
    McpViews.CatalogueView catalogue(List<McpServer> added) {
        return new McpViews.CatalogueView(catalogue.all().stream().map(supported -> {
            UUID at = added.stream().filter(server -> supported.isAt(server.address())
                            || catalogue.repository(server).filter(supported::equals).isPresent())
                    .map(McpServer::id).findFirst().orElse(null);
            McpViews.SameServiceView same = at != null ? null : added.stream()
                    .filter(server -> supported.sameServiceAs(server.address()))
                    .filter(server -> catalogue.at(server.address()).isEmpty())
                    .map(server -> new McpViews.SameServiceView(server.id(), server.name())).findFirst().orElse(null);
            return new McpViews.SupportedView(supported.id(), supported.name(), supported.group().name(),
                    supported.address(), at, same);
        }).toList(), catalogue.ownServers());
    }

    /** The current workspace's agents' uses of MCP tools, by server and tool. */
    Map<UUID, Map<String, List<AgentBriefs.McpToolUse>>> uses() {
        return agents.mcpToolUses().stream().collect(Collectors.groupingBy(AgentBriefs.McpToolUse::serverId,
                Collectors.groupingBy(AgentBriefs.McpToolUse::tool)));
    }

    List<AgentBriefs.McpToolUse> usesOf(UUID serverId) {
        return agents.mcpToolUses().stream().filter(use -> use.serverId().equals(serverId)).toList();
    }

    McpViews.ServerView server(McpServer server) {
        return server(server, uses().getOrDefault(server.id(), Map.of()));
    }

    McpViews.ServerView server(McpServer server, Map<String, List<AgentBriefs.McpToolUse>> uses) {
        return new McpViews.ServerView(server.id(), server.name(), server.address(), server.auth(), server.shownIcon(),
                server.logo() == null ? null : new McpViews.LogoView(server.logo().address(), server.logo().fetchedAt()),
                server.status(), server.tools().stream().map(tool -> tool(tool, uses.getOrDefault(tool.name(),
                        List.of()))).toList(), server.addedAt(), server.checkedAt(),
                catalogue.view(server).orElse(null), ordered(catalogue.roles(server)),
                ordered(catalogue.playable(server)), through(server));
    }

    private McpViews.ThroughView through(McpServer server) {
        Set<String> tools = catalogue.toolsThrough(server);
        return tools.isEmpty() ? null : catalogue.through(server.address())
                .map(host -> new McpViews.ThroughView(host.name(), server.tools().stream().map(McpTool::name)
                        .filter(tools::contains).toList())).orElse(null);
    }

    private static List<ConnectionRole> ordered(Set<ConnectionRole> roles) {
        return roles.stream().sorted().toList();
    }

    McpViews.ConnectionView connection(McpConnections.Connection connection) {
        McpGateway.ServerFacts facts = connection.facts();
        List<McpViews.ToolView> tools = facts == null ? List.of()
                : facts.tools().stream().map(tool -> tool(tool, List.of())).toList();
        return new McpViews.ConnectionView(connection.id(), connection.serverId(), connection.status(),
                connection.signInUrl(), connection.credential() == null ? null : connection.credential().auth(),
                facts == null ? null : suggestedName(connection, facts), facts == null ? null : facts.icon(), tools,
                connection.error(), catalogue.takesTokens(connection.address()));
    }

    static McpViews.ToolView tool(McpTool tool, List<AgentBriefs.McpToolUse> uses) {
        return new McpViews.ToolView(tool.name(), tool.title(), tool.description(), tool.readOnly(), tool.allowed(),
                uses.stream().map(use -> new McpViews.AgentUseView(use.agentId(), use.agentName(), use.where(),
                        use.archived())).toList());
    }

    /** The name the server shows people, else its own name, else its host; cut to what a name may hold. */
    private static String suggestedName(McpConnections.Connection connection, McpGateway.ServerFacts facts) {
        String name = !blank(facts.title()) ? facts.title() : !blank(facts.name()) ? facts.name()
                : connection.address().getHost();
        name = name.strip();
        return name.codePointCount(0, name.length()) <= McpServer.MAX_NAME_LENGTH ? name
                : name.substring(0, name.offsetByCodePoints(0, McpServer.MAX_NAME_LENGTH)).strip();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
