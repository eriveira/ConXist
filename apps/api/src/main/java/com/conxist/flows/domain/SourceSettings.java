package com.conxist.flows.domain;

import java.util.UUID;

/**
 * What a source box reads: one source ConXist keeps (its meetings) or one folder of the workspace's storage (its
 * files), never both.
 *
 * @param folder relative to the workspace's storage folder, ending in {@code /}
 */
public record SourceSettings(UUID sourceId, String folder) {

    public SourceSettings {
        folder = Folders.optional(folder);
        if ((sourceId == null) == (folder == null)) {
            throw new InvalidFlow("source-invalid", "A source box reads one source or one folder.");
        }
    }

    public static SourceSettings source(UUID sourceId) {
        return new SourceSettings(sourceId, null);
    }

    public static SourceSettings folder(String folder) {
        return new SourceSettings(null, folder);
    }
}
