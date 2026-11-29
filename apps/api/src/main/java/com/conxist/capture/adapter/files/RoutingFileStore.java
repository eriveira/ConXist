package com.conxist.capture.adapter.files;

import java.util.List;
import java.util.UUID;
import com.conxist.capture.application.FileStore;
import com.conxist.connectors.WorkspaceStorage;

/**
 * Keeps an upload where its workspace keeps files (ADR 0033): in the storage it connected, such as Cloudflare R2, else
 * in ConXist ({@link LocalFileStore}). A key says which: one for connected storage starts with
 * {@link WorkspaceStorage#REFERENCE_PREFIX}, so a file kept before a switch is still found, or left, where it is.
 */
public class RoutingFileStore implements FileStore {

    private final LocalFileStore local;
    private final WorkspaceStorage storage;

    public RoutingFileStore(LocalFileStore local, WorkspaceStorage storage) {
        this.local = local;
        this.storage = storage;
    }

    @Override
    public String store(UUID workspaceId, UUID sourceId, byte[] content) {
        String path = workspaceId + "/" + sourceId + "/" + UUID.randomUUID();
        return storage.put(workspaceId, path, content).orElseGet(() -> local.store(workspaceId, sourceId, content));
    }

    @Override
    public void delete(String key) {
        if (WorkspaceStorage.holds(key)) {
            storage.delete(key);
        } else {
            local.delete(key);
        }
    }

    @Override
    public void deleteWorkspace(UUID workspaceId) {
        local.deleteWorkspace(workspaceId);
    }

    @Override
    public String pathOf(String key) {
        return WorkspaceStorage.path(key);
    }

    @Override
    public Runnable workspaceRemoval(UUID workspaceId, List<String> keys) {
        Runnable connected = storage.removal(workspaceId, keys);
        return () -> {
            local.deleteWorkspace(workspaceId);
            connected.run();
        };
    }
}
