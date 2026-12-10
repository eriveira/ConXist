package com.conxist.connectors.application;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;

/** The MCP servers of each workspace and their credentials, which are stored only encrypted. */
public interface McpServerRepository {

    /** The workspace's servers, by name. */
    List<McpServer> findAll(UUID workspaceId);

    Optional<McpServer> find(UUID workspaceId, UUID serverId);

    /** Saves a new server unless the workspace has another one with its name (ignoring case). */
    boolean insertIfNameFree(McpServer server, McpCredential credential);

    /**
     * Saves the server's name, the logo it found, its tools and status; not its roles ({@link #saveRoles}), nor the logo
     * a person chose. False when the name is taken by another of its servers.
     */
    boolean update(McpServer server);

    /**
     * Moves the server to another address of the same service (Bitbucket on the Atlassian server a workspace already
     * has): its address, name, tools, status and roles, and the credential when one is given, else the one it has.
     * False when it is no longer at {@code from}, or the name is taken by another of its servers.
     */
    boolean moveTo(McpServer server, URI from, McpCredential credential);

    /**
     * Sets only the status, such as when a server refuses ConXist's sign-in during a call: the rest of the row may have
     * changed while the call was out, and a copy read before it must not be written back.
     */
    boolean markStatus(UUID workspaceId, UUID serverId, McpServer.Status status, Instant at);

    /** Saves only the roles it plays (ADR 0032), so no other write undoes them. False when it is gone. */
    boolean saveRoles(UUID workspaceId, UUID serverId, Set<ConnectionRole> roles);

    /** Saves the logo a person chose for the server, or null to show the one ConXist found. False when it is gone. */
    boolean saveLogo(UUID workspaceId, UUID serverId, McpServer.Logo logo);

    Optional<McpCredential> credential(UUID workspaceId, UUID serverId);

    void saveCredential(UUID workspaceId, UUID serverId, McpCredential credential);

    boolean delete(UUID workspaceId, UUID serverId);
}
