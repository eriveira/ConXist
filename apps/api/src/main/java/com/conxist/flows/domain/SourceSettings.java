package com.conxist.flows.domain;

import java.util.UUID;

/**
 * What a source box reads, one of three (ADR 0044, ADR 0045): a source ConXist keeps (its meetings), a connection
 * read live (the meetings of one that plays Source, such as a Plaud connection, or, with {@code repository}, a
 * repository of one that plays Repository, ADR 0068), or a folder of the workspace's storage that agents can read
 * (its files).
 *
 * @param folder     relative to the workspace's storage folder, ending in {@code /}
 * @param repository only with {@code connectionId}: the repository read, and what of it
 */
public record SourceSettings(UUID sourceId, String folder, UUID connectionId, RepositoryRead repository) {

    public SourceSettings {
        folder = Folders.optional(folder);
        int set = (sourceId == null ? 0 : 1) + (folder == null ? 0 : 1) + (connectionId == null ? 0 : 1);
        if (set != 1) {
            throw new InvalidFlow("source-invalid", "A source box reads one source, one connection or one folder.");
        }
        if (repository != null && connectionId == null) {
            throw new InvalidFlow("source-invalid", "A repository is read through a connection.");
        }
    }

    /** One of three, read from a meeting source, a folder or a connection's meetings. */
    public SourceSettings(UUID sourceId, String folder, UUID connectionId) {
        this(sourceId, folder, connectionId, null);
    }

    public static SourceSettings source(UUID sourceId) {
        return new SourceSettings(sourceId, null, null);
    }

    public static SourceSettings folder(String folder) {
        return new SourceSettings(null, folder, null);
    }

    public static SourceSettings connection(UUID connectionId) {
        return new SourceSettings(null, null, connectionId);
    }

    public static SourceSettings repository(UUID connectionId, RepositoryRead repository) {
        return new SourceSettings(null, null, connectionId, repository);
    }
}
