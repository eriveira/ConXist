package com.conxist.connectors.domain;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * An MCP server a workspace added (ADR 0017): its name in ConXist, its address, how ConXist signs in, the logo it
 * gives, and the tools it lists with the ones agents may use. The credential itself is kept apart, encrypted.
 *
 * @param icon   the logo ConXist found (the server's, else its site's) as a {@code data:image/...} address, or null
 * @param logo   the logo a person chose instead, or null to show the one ConXist found
 * @param status how the server answered when last asked
 * @param roles  what it does for the workspace (ADR 0032), at least one; null for a server added before roles, which
 *               plays what it did: a source when ConXist has a view for it, and a tool for the tools agents may use
 */
public record McpServer(UUID id, UUID workspaceId, String name, URI address, McpAuth auth, String icon, Logo logo,
        List<McpTool> tools, Status status, Instant addedAt, Instant checkedAt, Set<ConnectionRole> roles) {

    /**
     * A logo a person chose by its address (ADR 0022). ConXist fetched it once and keeps its own copy, so it still
     * shows if that address changes.
     *
     * @param image     the copy, as a {@code data:image/...} address
     * @param address   where it was fetched from, to show the person; null when a person uploaded it (ADR 0027)
     * @param fetchedAt when
     */
    public record Logo(String image, URI address, Instant fetchedAt) {
        public Logo {
            Objects.requireNonNull(image, "image");
            Objects.requireNonNull(fetchedAt, "fetchedAt");
        }
    }

    public static final int MAX_NAME_LENGTH = 60;
    /** A server may list more; the rest are left out, in the order the server lists them. */
    public static final int MAX_TOOLS = 200;

    public enum Status {
        /** It answered with its tools. */
        WORKS,
        /** It refused the credential: the person signs in again, or pastes a new token. */
        SIGN_IN_NEEDED,
        /** It did not answer, or not as an MCP server. */
        UNREACHABLE
    }

    public McpServer {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(workspaceId, "workspaceId");
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(auth, "auth");
        name = requireName(name);
        tools = List.copyOf(tools.size() > MAX_TOOLS ? tools.subList(0, MAX_TOOLS) : tools);
        if (tools.stream().map(McpTool::name).distinct().count() < tools.size()) {
            throw new InvalidMcp("tool-twice", "This server lists the same tool twice.");
        }
        status = Objects.requireNonNullElse(status, Status.WORKS);
        if (roles != null) {
            if (roles.isEmpty()) {
                throw new InvalidMcp("role-required", "A connection keeps at least one role. Remove it instead.");
            }
            roles = Set.copyOf(EnumSet.copyOf(roles));
        }
    }

    /** A server just added: the tools the person ticked are allowed, the rest are not. */
    public static McpServer add(UUID id, UUID workspaceId, String name, URI address, McpAuth auth, String icon,
            List<McpTool> listed, Set<String> allowed, Instant now) {
        McpServer server = new McpServer(id, workspaceId, name, address, auth, icon, null,
                listed.stream().map(tool -> tool.withAllowed(false)).toList(), Status.WORKS, now, now, null);
        return server.allow(allowed);
    }

    /** Exactly these tools are allowed. Every name must be one the server lists. */
    public McpServer allow(Set<String> allowed) {
        Map<String, McpTool> byName = byName();
        if (!byName.keySet().containsAll(allowed)) {
            throw new InvalidMcp("tool-unknown", "This server no longer lists one of these tools. Check for new tools.");
        }
        return withTools(tools.stream().map(tool -> tool.withAllowed(allowed.contains(tool.name()))).toList());
    }

    public McpServer renamed(String newName) {
        return new McpServer(id, workspaceId, newName, address, auth, icon, logo, tools, status, addedAt,
                checkedAt, roles);
    }

    /**
     * The server's tool list as it is now. A tool it still lists keeps its tick, unless it only read before and may
     * change things now, or it changes things and now says or takes something else: the person allowed the tool they
     * were shown, not another one under the same name (ADR 0022). A new tool starts off, so nothing new reaches agents
     * without the person; a tool it no longer lists is gone.
     */
    public McpServer listed(List<McpTool> fresh, String newIcon, Instant now) {
        Map<String, McpTool> known = byName();
        List<McpTool> merged = new ArrayList<>();
        for (McpTool tool : fresh) {
            McpTool before = known.get(tool.name());
            merged.add(tool.withAllowed(before != null && before.allowed() && stillAllowed(before, tool)));
        }
        return new McpServer(id, workspaceId, name, address, auth, newIcon == null ? icon : newIcon, logo, merged,
                Status.WORKS, addedAt, now, roles);
    }

    private static boolean stillAllowed(McpTool before, McpTool now) {
        if (now.readOnly()) {
            return true;
        }
        return !before.readOnly() && Objects.equals(before.description(), now.description())
                && Objects.equals(before.inputSchema(), now.inputSchema());
    }

    /** The names of tools the fresh list has that this one does not. */
    public List<String> newIn(List<McpTool> fresh) {
        Set<String> known = byName().keySet();
        return fresh.stream().map(McpTool::name).filter(tool -> !known.contains(tool)).toList();
    }

    public McpServer withStatus(Status newStatus, Instant now) {
        return new McpServer(id, workspaceId, name, address, auth, icon, logo, tools, newStatus, addedAt, now, roles);
    }

    /** The server signs in another way now, for example a new token in place of an expired sign-in. */
    public McpServer signedInWith(McpAuth newAuth) {
        return new McpServer(id, workspaceId, name, address, newAuth, icon, logo, tools, status, addedAt,
                checkedAt, roles);
    }

    /**
     * Reads these tools of another address of its service too (ADR 0065: Bitbucket's, on the Atlassian connection the
     * workspace already has), signing in as {@code newAuth}. What it had stays as it was, ticks included; a name both
     * list is the new address's, as calls go there. Of the new tools exactly {@code allowedMore} are allowed. Refused
     * when both lists together pass {@link #MAX_TOOLS}, rather than cut any.
     */
    public McpServer readingAlso(List<McpTool> more, Set<String> allowedMore, McpAuth newAuth, Instant now) {
        Set<String> moreNames = new HashSet<>();
        more.forEach(tool -> moreNames.add(tool.name()));
        if (!moreNames.containsAll(allowedMore)) {
            throw new InvalidMcp("tool-unknown", "This server no longer lists one of these tools. Check for new tools.");
        }
        List<McpTool> merged = new ArrayList<>(tools.stream().filter(tool -> !moreNames.contains(tool.name())).toList());
        more.forEach(tool -> merged.add(tool.withAllowed(false)));
        if (merged.size() > MAX_TOOLS) {
            throw new InvalidMcp("too-many-tools", "This connection would list more than " + MAX_TOOLS
                    + " tools. Untick or remove some first.");
        }
        Set<String> allowed = new HashSet<>(allowedMore);
        tools.stream().filter(McpTool::allowed).map(McpTool::name).filter(name -> !moreNames.contains(name))
                .forEach(allowed::add);
        return new McpServer(id, workspaceId, name, address, Objects.requireNonNull(newAuth, "newAuth"), icon, logo,
                merged, Status.WORKS, addedAt, now, roles).allow(allowed);
    }

    /** No longer lists these tools, such as Bitbucket's when it stops playing Repository (ADR 0065). */
    public McpServer without(Set<String> names) {
        return withTools(tools.stream().filter(tool -> !names.contains(tool.name())).toList());
    }

    /** The logo to show: the one a person chose, else the one ConXist found; null when there is neither. */
    public String shownIcon() {
        return logo != null ? logo.image() : icon;
    }

    /** Shows this logo in place of the one ConXist found; null goes back to the found one. */
    public McpServer withLogo(Logo newLogo) {
        return new McpServer(id, workspaceId, name, address, auth, icon, newLogo, tools, status, addedAt,
                checkedAt, roles);
    }

    /** Plays exactly these roles from now on. */
    public McpServer withRoles(Set<ConnectionRole> newRoles) {
        return new McpServer(id, workspaceId, name, address, auth, icon, logo, tools, status, addedAt, checkedAt,
                Objects.requireNonNull(newRoles, "newRoles"));
    }

    public boolean allows(String tool) {
        McpTool found = byName().get(tool);
        return found != null && found.allowed();
    }

    public Optional<McpTool> tool(String name) {
        return Optional.ofNullable(byName().get(name));
    }

    private McpServer withTools(List<McpTool> newTools) {
        return new McpServer(id, workspaceId, name, address, auth, icon, logo, newTools, status, addedAt,
                checkedAt, roles);
    }

    private Map<String, McpTool> byName() {
        Map<String, McpTool> map = new LinkedHashMap<>();
        tools.forEach(tool -> map.put(tool.name(), tool));
        return map;
    }

    private static String requireName(String name) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty()) {
            throw new InvalidMcp("name-required", "Give the server a name.");
        }
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_NAME_LENGTH) {
            throw new InvalidMcp("name-too-long", "Keep the name to " + MAX_NAME_LENGTH + " characters.");
        }
        return trimmed;
    }
}
