package com.conxist.connectors;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * What a module that keeps files in a workspace's storage knows of them, so the storage explorer (ADR 0036) can name a
 * source's folder after the source and link a file to its document. Capture answers it; with nothing to say, the
 * explorer shows the raw names.
 */
public interface StoredFileLabels {

    /** The document a stored file holds, and the source it belongs to. */
    record Document(UUID sourceId, String sourceName, UUID documentId, String title) {
    }

    /**
     * The names of these sources of {@code workspaceId}, which is the current workspace; an id not listed is not one of
     * its sources.
     */
    Map<UUID, String> sourceNames(UUID workspaceId, Collection<UUID> sourceIds);

    /**
     * The documents these references hold, by reference (as {@link WorkspaceStorage#put} returned it); a reference
     * not listed holds none.
     */
    Map<String, Document> documents(UUID workspaceId, Collection<String> references);
}
