package com.conxist.connectors;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * What a module that keeps files in a workspace's storage knows of them, so the storage explorer (ADR 0036) can name a
 * source's folder after the source and link a file to its document. Capture answers it; with nothing to say, the
 * explorer shows the raw names. Flows read {@link #readingFolders} to check that agents can read a folder a flow reads
 * (ADR 0045).
 */
public interface StoredFileLabels {

    /** The document a stored file holds, and the source it belongs to. */
    record Document(UUID sourceId, String sourceName, UUID documentId, String title) {
    }

    /**
     * A folder of the storage whose files ConXist reads, so agents can use their text (ADR 0038): an upload source holds
     * what it read. {@code reading} is false once a person turned it off; the source stays, empty, to turn on again.
     */
    record ReadingFolder(String folder, UUID sourceId, String sourceName, boolean reading) {
    }

    /**
     * What ConXist reads of these folders of {@code workspaceId} (relative to its folder, each ending in {@code /}), by
     * folder; a folder not listed was never turned on.
     */
    Map<String, ReadingFolder> readingFolders(UUID workspaceId, Collection<String> folders);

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
