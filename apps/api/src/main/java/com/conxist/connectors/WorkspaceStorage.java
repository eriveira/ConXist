package com.conxist.connectors;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The storage a workspace connected (ADR 0033), for modules that keep files, such as Capture's uploads. With none
 * connected, they keep files themselves. A file stored here is named by a reference that says which connection holds
 * it, so a file kept before the workspace switched storage is never looked for in the new one.
 */
public interface WorkspaceStorage {

    /** How a reference to a file in connected storage starts; Cloudflare R2 is the only kind so far. */
    String REFERENCE_PREFIX = "r2:";

    /** True when a reference names a file this storage holds, rather than one kept in ConXist. */
    static boolean holds(String reference) {
        return reference != null && reference.startsWith(REFERENCE_PREFIX);
    }

    /** The reference to a file at {@code path} ({@code {workspace}/...}) in the storage connection {@code connectionId}. */
    static String reference(UUID connectionId, String path) {
        return REFERENCE_PREFIX + connectionId + ":" + path;
    }

    /** The path inside a reference, such as {@code {workspace}/{source}/{file}}; the reference itself otherwise. */
    static String path(String reference) {
        if (!holds(reference)) {
            return reference;
        }
        int at = reference.indexOf(':', REFERENCE_PREFIX.length());
        return at < 0 ? "" : reference.substring(at + 1);
    }

    /**
     * Stores a file in the workspace's storage, at a path ConXist made that starts with the workspace's id.
     *
     * @return the file's reference, or empty when the workspace has no storage connected
     */
    Optional<String> put(UUID workspaceId, String path, byte[] content);

    /**
     * Removes a file by its reference. A file in storage the workspace no longer has connected stays where it is: the
     * call fails, and the caller logs it.
     */
    void delete(String reference);

    /**
     * Readies the removal of a deleted workspace's files while its storage connection can still be read; run it once
     * the deletion has committed. References kept elsewhere are left out.
     */
    Runnable removal(UUID workspaceId, List<String> references);
}
