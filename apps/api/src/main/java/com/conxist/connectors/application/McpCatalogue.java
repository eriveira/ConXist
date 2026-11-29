package com.conxist.connectors.application;

import java.net.URI;
import java.util.List;
import java.util.Optional;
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

    /** Whether a person may add a server at this address. */
    public boolean allows(URI address) {
        return ownServers || at(address).isPresent();
    }

    /** Whether a person may add their own server or API, outside the list. */
    public boolean ownServers() {
        return ownServers;
    }
}
