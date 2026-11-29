package com.conxist.connectors.domain;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The tools agents may use on the workspace's own storage (ADR 0037). The two that only read start allowed; writing
 * and deleting change things, so a person ticks them after a warning (ADR 0022).
 */
public enum StorageTool {

    LIST_FILES("list_files", false),
    READ_FILE("read_file", false),
    WRITE_FILE("write_file", true),
    DELETE_FILE("delete_file", true);

    /** What a workspace that never ticked any allows. */
    public static final List<StorageTool> DEFAULT = List.of(LIST_FILES, READ_FILE);

    private final String id;
    private final boolean changesThings;

    StorageTool(String id, boolean changesThings) {
        this.id = id;
        this.changesThings = changesThings;
    }

    /** The name the workspace ticks it under and an agent picks it by, such as {@code read_file}. */
    public String id() {
        return id;
    }

    public boolean changesThings() {
        return changesThings;
    }

    public static Optional<StorageTool> of(String id) {
        return Arrays.stream(values()).filter(tool -> tool.id.equals(id)).findFirst();
    }
}
