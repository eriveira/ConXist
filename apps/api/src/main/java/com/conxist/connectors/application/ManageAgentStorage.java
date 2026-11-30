package com.conxist.connectors.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.conxist.agents.AgentBriefs;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.connectors.domain.AgentFolder;
import com.conxist.connectors.domain.InvalidStorage;
import com.conxist.connectors.domain.StoragePath;
import com.conxist.connectors.domain.StorageReach;
import com.conxist.connectors.domain.StorageTool;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;

/**
 * What the workspace lets agents do in its own storage (ADR 0037), set in Settings › Connections: which storage tools
 * they may use, and the folders they may reach, the most any agent gets. A source's folder can only be read, and
 * ConXist's own folder is never offered. Nothing an agent uses can be taken away: an agent first lets go of it.
 */
public final class ManageAgentStorage {

    public static final int MAX_FOLDERS = 50;

    private final AgentStorageRepository settings;
    private final AllowedAgentStorage allowed;
    private final StorageRepository connections;
    private final StoredFileLabels labels;
    private final AgentBriefs agents;
    private final CurrentWorkspace workspace;
    private final Clock clock;

    public ManageAgentStorage(AgentStorageRepository settings, AllowedAgentStorage allowed,
            StorageRepository connections, StoredFileLabels labels, AgentBriefs agents, CurrentWorkspace workspace,
            Clock clock) {
        this.allowed = allowed;
        this.settings = settings;
        this.connections = connections;
        this.labels = labels;
        this.workspace = workspace;
        this.agents = agents;
        this.clock = clock;
    }

    /** A storage tool, whether agents may use it, the agents that use it, and whether Tuga reads with it. */
    public record ToolView(String tool, boolean allowed, boolean changesThings, List<String> usedBy, boolean tuga) {
    }

    /**
     * A folder agents may reach; {@code source} names the source whose folder it is in, else null. {@code tuga}: Tuga
     * may write in it (ADR 0041), only where agents may write.
     */
    public record FolderView(String path, boolean writable, String source, List<String> usedBy, boolean tuga) {
    }

    public record AgentStorageView(List<ToolView> tools, List<FolderView> folders) {
    }

    public AgentStorageView view() {
        UUID workspaceId = workspace.id();
        List<StorageTool> allowedTools = allowed.allowedTools(workspaceId);
        List<StorageTool> tugaTools = settings.tugaTools(workspaceId);
        List<AgentBriefs.StorageUse> uses = agents.storageUses();
        List<ToolView> tools = java.util.Arrays.stream(StorageTool.values())
                .map(tool -> new ToolView(tool.id(), allowedTools.contains(tool), tool.changesThings(),
                        names(uses.stream().filter(use -> use.tools().contains(tool.id())).toList()),
                        tugaTools.contains(tool)))
                .toList();
        List<AgentFolder> folders = settings.folders(workspaceId);
        Map<UUID, String> sources = labels.sourceNames(workspaceId,
                folders.stream().map(folder -> AllowedAgentStorage.sourceIdOf(folder.path())).flatMap(Optional::stream).toList());
        List<String> tugaFolders = settings.tugaWriteFolders(workspaceId);
        List<FolderView> views = folders.stream().map(folder -> new FolderView(folder.path(), folder.writable(),
                AllowedAgentStorage.sourceIdOf(folder.path()).map(sources::get).orElse(null),
                names(uses.stream().filter(use -> usesInside(use, folder)).toList()),
                folder.writable() && tugaFolders.contains(folder.path()))).toList();
        return new AgentStorageView(tools, views);
    }

    /** Sets the tools agents may use; one an agent uses stays. */
    public AgentStorageView setTools(Collection<String> ids) {
        List<StorageTool> tools = new ArrayList<>();
        for (String id : new LinkedHashSet<>(ids)) {
            tools.add(StorageTool.of(id).orElseThrow(() -> new InvalidStorage("tool", "There is no storage tool " + id + ".")));
        }
        UUID workspaceId = workspace.id();
        requireStorage(workspaceId);
        List<String> kept = tools.stream().map(StorageTool::id).toList();
        List<AgentBriefs.StorageUse> broken = agents.storageUses().stream()
                .filter(use -> !kept.containsAll(use.tools())).toList();
        if (!broken.isEmpty()) {
            throw inUse("tool-in-use", "Agents use this tool", broken);
        }
        settings.saveTools(workspaceId, java.util.Arrays.stream(StorageTool.values()).filter(tools::contains).toList(),
                clock.instant());
        return view();
    }

    /**
     * Sets the storage tools Tuga may use (ADR 0040). Writing and deleting (ADR 0041) only ever happen in folders a
     * person lets Tuga write in, and only when the person presses for each change in the chat.
     */
    public AgentStorageView setTugaTools(Collection<String> ids) {
        List<StorageTool> tools = new ArrayList<>();
        for (String id : new LinkedHashSet<>(ids)) {
            tools.add(StorageTool.of(id).orElseThrow(() -> new InvalidStorage("tool", "There is no storage tool " + id + ".")));
        }
        UUID workspaceId = workspace.id();
        requireStorage(workspaceId);
        settings.saveTugaTools(workspaceId, java.util.Arrays.stream(StorageTool.values()).filter(tools::contains).toList(),
                clock.instant());
        return view();
    }

    /** Lets Tuga write in a folder agents may write to (ADR 0041), or stops it. Never a source's folder. */
    public AgentStorageView setTugaFolder(String rawPath, boolean on) {
        String path = StoragePath.folder(rawPath);
        UUID workspaceId = workspace.id();
        requireStorage(workspaceId);
        if (on && (path.isEmpty() || StoragePath.reserved(path) || allowed.isSourceFolder(workspaceId, path)
                || allowed.inReadingFolder(workspaceId, path))) {
            throw new InvalidStorage("tuga-folder", "Tuga writes only in a folder agents may write to, never a source's.");
        }
        if (!settings.setTugaWritable(workspaceId, path, on) && on) {
            throw new InvalidStorage("tuga-folder", "Let agents write in this folder first; Tuga writes only where they may.");
        }
        return view();
    }

    /** Adds a folder agents may reach, or changes whether they may write in it. */
    public AgentStorageView setFolder(String rawPath, boolean writable) {
        String path = StoragePath.folder(rawPath);
        if (path.isEmpty() || StoragePath.reserved(path)) {
            throw new InvalidStorage("agent-folder", "Pick a folder inside the workspace's folder, other than ConXist's own.");
        }
        UUID workspaceId = workspace.id();
        requireStorage(workspaceId);
        if (writable && allowed.isSourceFolder(workspaceId, path)) {
            throw new InvalidStorage("source-read-only", "A source's folder can only be read. Agents write to folders made"
                    + " for writing, like agents/.");
        }
        List<AgentFolder> folders = new ArrayList<>(settings.folders(workspaceId));
        boolean added = folders.stream().noneMatch(folder -> folder.path().equals(path));
        if (added && folders.size() >= MAX_FOLDERS) {
            throw new InvalidStorage("too-many-folders", "Agents can reach up to " + MAX_FOLDERS + " folders.");
        }
        folders.removeIf(folder -> folder.path().equals(path));
        folders.add(new AgentFolder(path, writable));
        requireStillReached(workspaceId, folders);
        settings.saveFolder(workspaceId, new AgentFolder(path, writable), clock.instant());
        return view();
    }

    public AgentStorageView removeFolder(String rawPath) {
        String path = StoragePath.folder(rawPath);
        UUID workspaceId = workspace.id();
        List<AgentFolder> folders = new ArrayList<>(settings.folders(workspaceId));
        folders.removeIf(folder -> folder.path().equals(path));
        requireStillReached(workspaceId, folders);
        settings.deleteFolder(workspaceId, path);
        return view();
    }

    /** Every agent's folders must still be reached, as they were, with the workspace's folders changed. */
    private void requireStillReached(UUID workspaceId, List<AgentFolder> folders) {
        List<String> sources = allowed.sourceFolders(workspaceId, folders);
        List<AgentBriefs.StorageUse> broken = agents.storageUses().stream().filter(use -> {
            StorageReach reach = new StorageReach(folders, use.read(), use.write(), sources);
            return !use.read().stream().allMatch(reach::canRead) || !use.write().stream().allMatch(reach::canWrite);
        }).toList();
        if (!broken.isEmpty()) {
            throw inUse("folder-in-use", "Agents use this folder", broken);
        }
    }

    private void requireStorage(UUID workspaceId) {
        if (connections.find(workspaceId).isEmpty()) {
            throw new ManageStorage.StorageGone();
        }
    }

    private static boolean usesInside(AgentBriefs.StorageUse use, AgentFolder folder) {
        return use.read().stream().anyMatch(folder::holds) || use.write().stream().anyMatch(folder::holds);
    }

    private static Conflict inUse(String code, String what, List<AgentBriefs.StorageUse> uses) {
        return new Conflict("storage." + code, what + ": " + String.join(", ", names(uses))
                + ". Take it off those agents first.");
    }

    private static List<String> names(List<AgentBriefs.StorageUse> uses) {
        Set<String> names = new LinkedHashSet<>();
        uses.forEach(use -> names.add(use.agentName()));
        return List.copyOf(names);
    }
}
