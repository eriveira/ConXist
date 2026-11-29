package com.conxist.capture.application;

import java.util.List;
import java.util.UUID;

/**
 * Keeps the original bytes of an uploaded file: in the storage the workspace connected (ADR 0033), else in ConXist.
 */
public interface FileStore {

    /** Stores the content and returns the key it can be found by. */
    String store(UUID workspaceId, UUID sourceId, byte[] content);

    /** Removes a stored file, for example when saving its document failed. */
    void delete(String key);

    /** Deletes every file stored in ConXist for the workspace. */
    void deleteWorkspace(UUID workspaceId);

    /** The path a key names, {@code {workspace}/{source}/{file}}, whichever store holds it. */
    default String pathOf(String key) {
        return key;
    }

    /**
     * Readies the removal of a deleted workspace's files, given the keys of its uploads, while what it takes to reach
     * them still exists; the returned step runs once the deletion has committed.
     */
    default Runnable workspaceRemoval(UUID workspaceId, List<String> keys) {
        return () -> deleteWorkspace(workspaceId);
    }
}
