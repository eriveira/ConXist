package com.conxist.connectors.domain;

import java.util.List;

/**
 * Where one agent may read and write in the workspace's own storage (ADR 0037): only inside a folder it picked that is
 * also inside one the workspace lets agents reach; to write, inside a folder it picked to write to that is also inside
 * a writable one. Never ConXist's own folder or a source's folder: a source's files change only through the source.
 * Each path must already be checked by {@link StoragePath}.
 *
 * @param workspace     the folders the workspace lets agents reach
 * @param read          the folders the agent picked to read
 * @param write         the folders the agent picked to write to; it may read them too
 * @param sourceFolders the top folders of the workspace's sources, such as {@code {sourceId}/}
 */
public record StorageReach(List<AgentFolder> workspace, List<String> read, List<String> write,
        List<String> sourceFolders) {

    public StorageReach {
        workspace = List.copyOf(workspace);
        read = List.copyOf(read);
        write = List.copyOf(write);
        sourceFolders = List.copyOf(sourceFolders);
    }

    public boolean canRead(String path) {
        if (StoragePath.reserved(path)) {
            return false;
        }
        boolean picked = read.stream().anyMatch(path::startsWith) || write.stream().anyMatch(path::startsWith);
        return picked && workspace.stream().anyMatch(folder -> folder.holds(path));
    }

    public boolean canWrite(String path) {
        if (StoragePath.reserved(path) || sourceFolders.stream().anyMatch(path::startsWith)) {
            return false;
        }
        return write.stream().anyMatch(path::startsWith)
                && workspace.stream().anyMatch(folder -> folder.writable() && folder.holds(path));
    }

    /** The folders it may start from: those it picked that the workspace still lets it read, read ones first. */
    public List<String> starts() {
        return java.util.stream.Stream.concat(read.stream(), write.stream()).distinct().filter(this::canRead).toList();
    }
}
