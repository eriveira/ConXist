package com.conxist.connectors.application;

import java.net.URI;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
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
     * The code host a connection at {@code address} can read through another address of its service (ADR 0065): Bitbucket
     * for an Atlassian server a workspace added before ConXist offered Bitbucket. None for a supported server's own
     * address.
     */
    public Optional<SupportedServer> through(URI address) {
        return at(address).isPresent() ? Optional.empty() : servers.stream()
                .filter(supported -> supported.group() == SupportedServer.Group.REPOSITORIES)
                .filter(supported -> supported.sameServiceAs(address)).findFirst();
    }

    /** The code host at {@code to} that a connection at {@code from} can read through, keeping its own address. */
    public Optional<SupportedServer> repositoryThrough(URI from, URI to) {
        return through(from).filter(supported -> supported.isAt(to));
    }

    /**
     * The code host whose view the server opens: its own when it is one, else the one it reads through while it plays
     * Repository (ADR 0065).
     */
    public Optional<SupportedServer> repository(McpServer server) {
        Optional<SupportedServer> own = at(server.address())
                .filter(supported -> supported.group() == SupportedServer.Group.REPOSITORIES);
        return own.isPresent() ? own
                : through(server.address()).filter(supported -> plays(server, ConnectionRole.REPOSITORY));
    }

    /** The id of the view the server opens in Sources, if it has one (ADR 0030, ADR 0065). */
    public Optional<String> view(McpServer server) {
        return at(server.address()).or(() -> repository(server)).map(SupportedServer::id);
    }

    /**
     * Where a tool of the server is called: while it plays Repository, a tool of the code host it reads through goes to
     * that host's address, with the server's own sign-in (ADR 0065); every other tool to the server's own address.
     */
    public URI addressFor(McpServer server, String tool) {
        return reading(server).filter(supported -> supported.offered().contains(tool))
                .map(SupportedServer::address).orElse(server.address());
    }

    /** The server's tools that come from the code host it reads through while it plays Repository; else none. */
    public Set<String> toolsThrough(McpServer server) {
        return reading(server).map(supported -> server.tools().stream().map(McpTool::name)
                .filter(supported.offered()::contains).collect(Collectors.toSet())).orElse(Set.of());
    }

    /** The code host the server reads through, while it plays Repository and ConXist names that host's tools. */
    private Optional<SupportedServer> reading(McpServer server) {
        return through(server.address()).filter(supported -> !supported.offered().isEmpty())
                .filter(supported -> plays(server, ConnectionRole.REPOSITORY));
    }

    /**
     * What a connection that also plays Repository lists (ADR 0065): its own tools, then the code host's. A name both
     * list is the host's, as {@link #addressFor} calls it there.
     */
    public static McpGateway.ServerFacts withRepository(McpGateway.ServerFacts own, McpGateway.ServerFacts host) {
        Set<String> hosts = host.tools().stream().map(McpTool::name).collect(Collectors.toSet());
        List<McpTool> tools = new ArrayList<>(own.tools().stream().filter(tool -> !hosts.contains(tool.name())).toList());
        tools.addAll(host.tools());
        return new McpGateway.ServerFacts(own.name(), own.title(), own.icon(), tools);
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

    /**
     * The roles the server can play (ADR 0032): a server ConXist has no view for only serves agents. One that reads a code
     * host through it keeps Repository while it plays it; it gets it only from Add, which checks the sign-in reaches the
     * host (ADR 0065).
     */
    public Set<ConnectionRole> playable(McpServer server) {
        Optional<SupportedServer> supported = at(server.address());
        if (supported.isPresent()) {
            return supported.get().playable();
        }
        return through(server.address()).isPresent() && plays(server, ConnectionRole.REPOSITORY)
                ? Set.of(ConnectionRole.REPOSITORY, ConnectionRole.TOOL) : Set.of(ConnectionRole.TOOL);
    }

    /** The roles a server starts in when a person adds it. */
    public Set<ConnectionRole> startRoles(URI address) {
        return at(address).map(SupportedServer::startRoles).orElse(Set.of(ConnectionRole.TOOL));
    }

    /**
     * The roles the server plays: the one place that answers it. A server added before roles plays what it did: a tool,
     * and what its view plays too when ConXist has one. A code host that played Source before Repository was a role
     * plays Repository (ADR 0065).
     */
    public Set<ConnectionRole> roles(McpServer server) {
        Optional<SupportedServer> supported = at(server.address());
        if (server.roles() == null) {
            return supported.map(found -> Set.of(found.view(), ConnectionRole.TOOL)).orElse(Set.of(ConnectionRole.TOOL));
        }
        if (supported.isPresent() && supported.get().view() == ConnectionRole.REPOSITORY
                && server.roles().contains(ConnectionRole.SOURCE)) {
            Set<ConnectionRole> roles = EnumSet.copyOf(server.roles());
            roles.remove(ConnectionRole.SOURCE);
            roles.add(ConnectionRole.REPOSITORY);
            return Set.copyOf(roles);
        }
        return server.roles();
    }

    /** Whether the server plays this role. */
    public boolean plays(McpServer server, ConnectionRole role) {
        return roles(server).contains(role);
    }
}
