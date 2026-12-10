package com.conxist.connectors.application;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.Set;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;
import com.conxist.connectors.domain.McpTool;
import com.conxist.connectors.domain.SupportedServer;

/**
 * The MCP servers ConXist supports (ADR 0030). A workspace adds only these, unless {@code ownServers} lets a person
 * add any server by its address, and any API (ADR 0017, ADR 0027: on hold, the code stays).
 */
public final class McpCatalogue {

    private final List<SupportedServer> servers;
    private final boolean ownServers;

    public McpCatalogue(List<SupportedServer> servers, boolean ownServers) {
        this.servers = List.copyOf(servers);
        this.ownServers = ownServers;
    }

    public List<SupportedServer> all() {
        return servers;
    }

    /** The supported server at this address, if there is one. */
    public Optional<SupportedServer> at(URI address) {
        return servers.stream().filter(server -> server.isAt(address)).findFirst();
    }

    /**
     * The supported server a connection at {@code from} may move to, at {@code to}: another address of the same service
     * (an Atlassian server a workspace added before, for Bitbucket), so it keeps its sign-in.
     */
    public Optional<SupportedServer> movesTo(URI from, URI to) {
        return at(from).isPresent() ? Optional.empty() : at(to).filter(supported -> supported.sameServiceAs(from));
    }

    /**
     * What the server lists, less the tools ConXist doesn't offer for it (ADR 0055), so a tool it never offers is never
     * kept, shown or called.
     */
    public McpGateway.ServerFacts offered(URI address, McpGateway.ServerFacts facts) {
        return at(address).map(supported -> new McpGateway.ServerFacts(facts.name(), facts.title(), facts.icon(),
                facts.tools().stream().filter(tool -> supported.offers(tool.name()))
                        .map(tool -> supported.offered().isEmpty() ? tool : read(tool)).toList())).orElse(facts);
    }

    /** A sign-in asking only for the scopes ConXist may use on the server at this address (ADR 0057). */
    public McpGateway.SignIn narrowed(URI address, McpGateway.SignIn signIn) {
        return at(address).map(supported -> new McpGateway.SignIn(signIn.issuer(), signIn.authorizationEndpoint(),
                signIn.tokenEndpoint(), signIn.clientId(), signIn.resource(), supported.scope(signIn.scope())))
                .orElse(signIn);
    }

    /** Whether a person may paste a token for the server at this address (ADR 0061); always for others. */
    public boolean takesTokens(URI address) {
        return at(address).map(SupportedServer::takesTokens).orElse(true);
    }

    /** Whether a token pasted for the server at this address is of the kind it takes (ADR 0060); any for others. */
    public boolean takesToken(URI address, String token) {
        return at(address).map(supported -> supported.takes(token)).orElse(true);
    }

    /** The tools of the server at this address ConXist offers, to keep while its list is read (ADR 0057). */
    public Predicate<String> keeps(URI address) {
        return at(address).<Predicate<String>>map(supported -> supported::offers)
                .orElse(name -> true);
    }

    /**
     * A tool from ConXist's own list for a server: that list holds only reads (ADR 0055, ADR 0057), so it is a read
     * whether or not the server marks it {@code readOnlyHint}, and comes ticked like one.
     */
    private static McpTool read(McpTool tool) {
        return tool.readOnly() ? tool
                : new McpTool(tool.name(), tool.title(), tool.description(), true, tool.inputSchema(), tool.allowed());
    }

    /**
     * Whether ConXist offers this tool of the server now: checked at every call too, so a tool kept before ConXist
     * stopped offering it is never called (ADR 0055).
     */
    public boolean offers(McpServer server, String tool) {
        return at(server.address()).map(supported -> supported.offers(tool)).orElse(true);
    }

    /** Whether a person may add a server at this address. */
    public boolean allows(URI address) {
        return ownServers || at(address).isPresent();
    }

    /** Whether a person may add their own server or API, outside the list. */
    public boolean ownServers() {
        return ownServers;
    }

    /** The roles a server at this address can play (ADR 0032): a server ConXist has no view for only serves agents. */
    public Set<ConnectionRole> playable(URI address) {
        return at(address).map(SupportedServer::playable).orElse(Set.of(ConnectionRole.TOOL));
    }

    /** The roles a server starts in when a person adds it. */
    public Set<ConnectionRole> startRoles(URI address) {
        return at(address).map(SupportedServer::startRoles).orElse(Set.of(ConnectionRole.TOOL));
    }

    /**
     * The roles the server plays: the one place that answers it. A server added before roles plays what it did: a tool,
     * and a source too when ConXist has a view for it.
     */
    public Set<ConnectionRole> roles(McpServer server) {
        if (server.roles() != null) {
            return server.roles();
        }
        return at(server.address()).isPresent() ? Set.of(ConnectionRole.SOURCE, ConnectionRole.TOOL)
                : Set.of(ConnectionRole.TOOL);
    }

    /** Whether the server plays this role. */
    public boolean plays(McpServer server, ConnectionRole role) {
        return roles(server).contains(role);
    }
}
