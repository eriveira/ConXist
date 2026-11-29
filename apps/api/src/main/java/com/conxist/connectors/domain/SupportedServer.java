package com.conxist.connectors.domain;

import java.net.URI;
import java.util.Objects;
import java.util.Set;

/**
 * An MCP server ConXist supports (ADR 0030): a person adds it from the list, and it has its own view in Sources.
 *
 * @param id      the view the app shows for it, such as {@code plaud}
 * @param name    what the list calls it
 * @param group   the list's group: what the server gives the workspace
 * @param address the server's MCP address; a server a workspace added at this address gets the view
 */
public record SupportedServer(String id, String name, Group group, URI address) {

    public enum Group {
        /** It has content a person can look through. */
        SOURCES
    }

    /** The roles it can play (ADR 0031): a source has a view, and its tools may serve agents too. */
    public Set<ConnectionRole> playable() {
        return switch (group) {
            case SOURCES -> Set.of(ConnectionRole.SOURCE, ConnectionRole.TOOL);
        };
    }

    /** The roles it starts in when a person adds it: what its group gives, never a tool unless a person says so. */
    public Set<ConnectionRole> startRoles() {
        return switch (group) {
            case SOURCES -> Set.of(ConnectionRole.SOURCE);
        };
    }

    public SupportedServer {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(address, "address");
    }

    /**
     * The same server: scheme, host, port and path, ignoring case in the scheme and host, a trailing slash and a port
     * written as the scheme's default. An address with a user, a query or a fragment is never the server's, so what is
     * stored is always the plain address.
     */
    public boolean isAt(URI other) {
        return other != null && other.getRawUserInfo() == null && other.getRawQuery() == null
                && other.getRawFragment() == null
                && address.getScheme().equalsIgnoreCase(String.valueOf(other.getScheme()))
                && address.getHost().equalsIgnoreCase(String.valueOf(other.getHost()))
                && port(address) == port(other) && path(address).equals(path(other));
    }

    private static int port(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "http".equalsIgnoreCase(uri.getScheme()) ? 80 : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : -1;
    }

    private static String path(URI uri) {
        String path = uri.getPath() == null ? "" : uri.getPath();
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }
}
