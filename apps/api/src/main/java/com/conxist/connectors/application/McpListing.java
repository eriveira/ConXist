package com.conxist.connectors.application;

import java.net.URI;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;

/**
 * What a connection lists, of the tools ConXist offers: its own address's, and while it plays Repository through
 * another address of its service (ADR 0065: Bitbucket's, on an Atlassian connection), that code host's too, read with
 * the same sign-in.
 */
public final class McpListing {

    private final McpGateway gateway;
    private final McpCatalogue catalogue;

    public McpListing(McpGateway gateway, McpCatalogue catalogue) {
        this.gateway = gateway;
        this.catalogue = catalogue;
    }

    /** What the address lists, less what ConXist doesn't offer there. */
    McpGateway.ServerFacts at(URI address, String token) {
        return catalogue.offered(address, gateway.list(address, token, catalogue.keeps(address)));
    }

    /** What the server lists, with the code host it reads through while it plays Repository. */
    McpGateway.ServerFacts of(McpServer server, String token) {
        McpGateway.ServerFacts own = at(server.address(), token);
        return catalogue.through(server.address()).filter(host -> catalogue.plays(server, ConnectionRole.REPOSITORY))
                .map(host -> McpCatalogue.withRepository(own, at(host.address(), token))).orElse(own);
    }
}
