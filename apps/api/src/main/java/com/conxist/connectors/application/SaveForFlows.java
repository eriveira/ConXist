package com.conxist.connectors.application;

import com.conxist.connectors.FolderFiles;
import com.conxist.connectors.domain.InvalidStorage;
import com.conxist.connectors.domain.StoragePath;
import com.conxist.platform.CurrentWorkspace;

/**
 * A flow's Save box (ADR 0046, ADR 0054): the explorer upload's checks, and never in a source's folder or a folder
 * ConXist reads for an upload source, checked again on every save, since what is saved may come from customer data.
 */
public final class SaveForFlows implements FolderFiles {

    private final BrowseStorage storage;
    private final AllowedAgentStorage allowed;
    private final CurrentWorkspace workspace;

    public SaveForFlows(BrowseStorage storage, AllowedAgentStorage allowed, CurrentWorkspace workspace) {
        this.storage = storage;
        this.allowed = allowed;
        this.workspace = workspace;
    }

    @Override
    public String put(String rawFolder, String name, byte[] content, boolean replace) {
        String folder = StoragePath.folder(rawFolder);
        if (folder.isEmpty() || allowed.isSourceFolder(workspace.id(), folder)
                || allowed.inReadingFolder(workspace.id(), folder)) {
            throw new InvalidStorage("source-folder", "A flow can't save in a source's folder. Pick another folder.");
        }
        return storage.upload(folder, name, content,
                replace ? BrowseStorage.IfExists.REPLACE : BrowseStorage.IfExists.KEEP_BOTH).path();
    }

    @Override
    public boolean taken(String folder, String name) {
        return storage.taken(folder, name);
    }
}
