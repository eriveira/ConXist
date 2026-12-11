package com.conxist.connectors.domain;

import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * An MCP server ConXist supports (ADR 0030): a person adds it from the list, and it has its own view in Sources.
 *
 * @param id      the view the app shows for it, such as {@code plaud}
 * @param name    what the list calls it
 * @param group   the list's group: what the server gives the workspace
 * @param address the server's MCP address; a server a workspace added at this address gets the view
 * @param offered the tools of the server ConXist offers a workspace; empty offers every tool it lists (ADR 0055: a
 *                repository's merge, push and delete are never offered)
 * @param readScopes the sign-in scopes ConXist may ask for: reads only (ADR 0057); empty asks for what the server lists
 * @param tokenPrefix what a pasted token must start with; empty takes any (ADR 0060: GitHub takes only fine-grained
 *                    tokens, {@code github_pat_}, which are limited to the repositories and permissions picked); null
 *                    takes none: the server signs in on its own page and ConXist never asks for a token (ADR 0061)
 */
public record SupportedServer(String id, String name, Group group, URI address, Set<String> offered,
        Set<String> readScopes, String tokenPrefix) {

    public enum Group {
        /** It has content a person can look through. */
        SOURCES,
        /** Code repositories (ADR 0055, ADR 0057): code, pull requests and commits a person and agents read. */
        REPOSITORIES
    }

    public SupportedServer(String id, String name, Group group, URI address) {
        this(id, name, group, address, Set.of());
    }

    public SupportedServer(String id, String name, Group group, URI address, Set<String> offered) {
        this(id, name, group, address, offered, Set.of());
    }

    public SupportedServer(String id, String name, Group group, URI address, Set<String> offered,
            Set<String> readScopes) {
        this(id, name, group, address, offered, readScopes, null);
    }

    /** Whether a person may paste a token for the server at all (ADR 0061: Plaud and Bitbucket only sign in). */
    public boolean takesTokens() {
        return tokenPrefix != null;
    }

    /** Whether ConXist keeps this pasted token for the server: one of the kind it takes (ADR 0060). */
    public boolean takes(String token) {
        return takesTokens() && token != null && token.startsWith(tokenPrefix);
    }

    /**
     * The scopes to ask for, of those the server lists (space-separated, or null for none): only reads when ConXist
     * names them, so a token never carries a write ConXist won't use (ADR 0057). When the server lists none of them,
     * ConXist asks for its own reads and the sign-in fails rather than grant more.
     */
    public String scope(String listed) {
        if (readScopes.isEmpty()) {
            return listed;
        }
        List<String> kept = listed == null ? List.of()
                : Arrays.stream(listed.split(" ")).filter(readScopes::contains).toList();
        return String.join(" ", kept.isEmpty() ? new TreeSet<>(readScopes) : kept);
    }

    /**
     * One sign-in for a connection that reads this code host through it (ADR 0065): the scopes it had (else those its
     * sign-in lists), less any of this host's that ConXist doesn't read with, plus this host's reads. A scope names
     * this host when it holds its id, such as {@code write:bitbucket:...}, so a write to the host is never asked for.
     */
    public String scopeWith(String had, String listed) {
        Set<String> scopes = new LinkedHashSet<>();
        for (String each : (had == null ? "" : had).split(" ")) {
            boolean hostsOwn = each.toLowerCase(Locale.ROOT).contains(id.toLowerCase(Locale.ROOT));
            if (!each.isBlank() && (!hostsOwn || readScopes.contains(each))) {
                scopes.add(each);
            }
        }
        String reads = scope(listed);
        if (reads != null) {
            scopes.addAll(List.of(reads.split(" ")));
        }
        scopes.removeIf(String::isBlank);
        return scopes.isEmpty() ? null : String.join(" ", scopes);
    }

    /**
     * The roles it can play (ADR 0032): a source or a repository has a view (ADR 0065), and its tools may serve agents
     * too.
     */
    public Set<ConnectionRole> playable() {
        return Set.of(view(), ConnectionRole.TOOL);
    }

    /** The role its view plays: Source, or Repository for a code host (ADR 0065). */
    public ConnectionRole view() {
        return group == Group.REPOSITORIES ? ConnectionRole.REPOSITORY : ConnectionRole.SOURCE;
    }

    /**
     * The roles it starts in when a person adds it: what its group gives. A source is never a tool unless a person says
     * so; a repository is added with the tools the person ticked for agents, so it starts as both (ADR 0055).
     */
    public Set<ConnectionRole> startRoles() {
        return switch (group) {
            case SOURCES -> Set.of(ConnectionRole.SOURCE);
            case REPOSITORIES -> Set.of(ConnectionRole.REPOSITORY, ConnectionRole.TOOL);
        };
    }

    /** Whether ConXist offers this tool of the server to a workspace. */
    public boolean offers(String tool) {
        return offered.isEmpty() || offered.contains(tool);
    }

    public SupportedServer {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(address, "address");
        offered = Set.copyOf(Objects.requireNonNull(offered, "offered"));
        readScopes = Set.copyOf(Objects.requireNonNull(readScopes, "readScopes"));
    }

    /**
     * The same server: scheme, host, port and path, ignoring case in the scheme and host, a trailing slash and a port
     * written as the scheme's default. An address with a user or a fragment is never the server's, and its query must
     * be the supported address's own (Bitbucket's {@code ?tools=all}, ADR 0057; none for the others), so what is stored
     * is always the supported address.
     */
    public boolean isAt(URI other) {
        return other != null && other.getRawUserInfo() == null
                && Objects.equals(address.getRawQuery(), other.getRawQuery()) && other.getRawFragment() == null
                && address.getScheme().equalsIgnoreCase(String.valueOf(other.getScheme()))
                && address.getHost().equalsIgnoreCase(String.valueOf(other.getHost()))
                && port(address) == port(other) && path(address).equals(path(other));
    }

    /**
     * Another address of the same service: same scheme, host and port, but not this server's own address, such as an
     * Atlassian MCP server a workspace added before ConXist offered Bitbucket on it. Its sign-in is the service's, so
     * that connection can read this server's tools too (ADR 0065).
     */
    public boolean sameServiceAs(URI other) {
        return other != null && other.getRawUserInfo() == null && !isAt(other)
                && address.getScheme().equalsIgnoreCase(String.valueOf(other.getScheme()))
                && address.getHost().equalsIgnoreCase(String.valueOf(other.getHost())) && port(address) == port(other);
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
