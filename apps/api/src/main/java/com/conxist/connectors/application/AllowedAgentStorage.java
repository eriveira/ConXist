package com.conxist.connectors.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.agents.AgentStorage;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.connectors.domain.AgentFolder;
import com.conxist.connectors.domain.InvalidStorage;
import com.conxist.connectors.domain.StoragePath;
import com.conxist.connectors.domain.StorageReach;
import com.conxist.connectors.domain.StorageTool;
import com.conxist.platform.CurrentWorkspace;

/**
 * What the current workspace lets agents do in its own storage now (ADR 0037): the tools it allows and whether a folder
 * lies in its reach. It answers the agents module whether a draft's picks are still allowed, and the storage tools
 * check every call with it.
 */
public final class AllowedAgentStorage implements AgentStorage {

    private final AgentStorageRepository settings;
    private final StorageRepository connections;
    private final StoredFileLabels labels;
    private final CurrentWorkspace workspace;

    public AllowedAgentStorage(AgentStorageRepository settings, StorageRepository connections, StoredFileLabels labels,
            CurrentWorkspace workspace) {
        this.settings = settings;
        this.connections = connections;
        this.labels = labels;
        this.workspace = workspace;
    }

    @Override
    public boolean allowsTool(String tool) {
        UUID workspaceId = workspace.id();
        return connections.find(workspaceId).isPresent()
                && StorageTool.of(tool).map(allowedTools(workspaceId)::contains).orElse(false);
    }

    @Override
    public boolean reaches(String folder, boolean write) {
        UUID workspaceId = workspace.id();
        String path;
        try {
            path = StoragePath.folder(folder);
        } catch (InvalidStorage notAFolder) {
            return false;
        }
        StorageReach reach = new StorageReach(settings.folders(workspaceId), List.of(path), write ? List.of(path) : List.of(),
                sourceFolders(workspaceId, settings.folders(workspaceId)));
        return write ? reach.canWrite(path) : reach.canRead(path);
    }

    /** The tools the workspace lets agents use. */
    List<StorageTool> allowedTools(UUID workspaceId) {
        return settings.tools(workspaceId).orElse(StorageTool.DEFAULT);
    }

    /** The top folders of the workspace's sources among those folders, such as {@code {sourceId}/}. */
    List<String> sourceFolders(UUID workspaceId, List<AgentFolder> folders) {
        List<UUID> ids = folders.stream().map(folder -> sourceIdOf(folder.path())).flatMap(Optional::stream).distinct().toList();
        return labels.sourceNames(workspaceId, ids).keySet().stream().map(id -> id + "/").toList();
    }

    /** Whether a path lies in a source's folder; for an agent's write, checked on every call. */
    boolean isSourceFolder(UUID workspaceId, String path) {
        return sourceIdOf(path).map(id -> labels.sourceNames(workspaceId, List.of(id)).containsKey(id)).orElse(false);
    }

    /**
     * Whether a path (a folder ending in {@code /}, or a file) is in a folder ConXist reads for an upload source
     * (ADR 0038), on or off: that folder is a source's too, so Tuga never writes in it (ADR 0041).
     */
    boolean inReadingFolder(UUID workspaceId, String path) {
        List<String> folders = new java.util.ArrayList<>();
        for (int slash = path.indexOf('/'); slash > 0; slash = path.indexOf('/', slash + 1)) {
            folders.add(path.substring(0, slash + 1));
        }
        return !folders.isEmpty() && !labels.readingFolders(workspaceId, folders).isEmpty();
    }

    /** A source's folder is a top folder named by the source's id (ADR 0033). */
    static Optional<UUID> sourceIdOf(String path) {
        int slash = path.indexOf('/');
        if (slash <= 0) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(path.substring(0, slash)));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }
}
