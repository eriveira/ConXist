package com.conxist.capture.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The folders of a workspace's storage whose files ConXist reads, so agents can use their text (ADR 0038). An upload
 * source holds each one's documents; turning a folder off keeps the source, empty, so turning it on again reuses it.
 */
public interface ReadingFolderRepository {

    /** {@code folder} is relative to the workspace's own folder and ends in {@code /}, such as {@code contracts/}. */
    record Folder(UUID sourceId, UUID workspaceId, String folder, boolean reading) {
    }

    Optional<Folder> byFolder(UUID workspaceId, String folder);

    Optional<Folder> bySource(UUID workspaceId, UUID sourceId);

    List<Folder> byFolders(UUID workspaceId, Collection<String> folders);

    /** The workspace's folders that are on, by folder. */
    List<Folder> reading(UUID workspaceId);

    /** Saves the folder by its source, turning it on or off. */
    void save(Folder folder, Instant at);

    /** Saves the folder unless its source already has one. */
    void saveIfNew(Folder folder, Instant at);
}
