package com.conxist.connectors.adapter.mcp;

import java.net.URI;

/**
 * A sign-in ConXist registered with a server's owner, used in place of registering itself (RFC 7591), which some
 * servers don't offer (ADR 0055: GitHub's MCP server, through ConXist's own GitHub App). The secret is sent only to
 * the token endpoint, for this server's sign-in only, and never stored with a connection or printed.
 *
 * @param server the MCP server's address it signs in to
 */
public record PresetSignIn(URI server, URI authorizationEndpoint, URI tokenEndpoint, String clientId,
        String clientSecret) {

    boolean isFor(URI address) {
        return address != null && withoutSlash(server.toString()).equalsIgnoreCase(withoutSlash(address.toString()));
    }

    private static String withoutSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    @Override
    public String toString() {
        return "PresetSignIn[server=" + server + ", clientId=" + clientId + ", clientSecret=***]";
    }
}
