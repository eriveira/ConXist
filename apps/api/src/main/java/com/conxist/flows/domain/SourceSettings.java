package com.conxist.flows.domain;

import java.util.UUID;

/**
 * What a source box reads, one of three (ADR 0044, ADR 0045): a source ConXist keeps (its meetings), a connection
 * that plays Source and is read live (its meetings, such as a Plaud connection), or a folder of the workspace's
 * storage that agents can read (its files).
 *
 * @param folder relative to the workspace's storage folder, ending in {@code /}
 */
public record SourceSettings(UUID sourceId, String folder, UUID connectionId) {

    public SourceSettings {
        folder = Folders.optional(folder);
        int set = (sourceId == null ? 0 : 1) + (folder == null ? 0 : 1) + (connectionId == null ? 0 : 1);
        if (set != 1) {
            throw new InvalidFlow("source-invalid", "A source box reads one source, one connection or one folder.");
        }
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
}
