package com.conxist.flows.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A flow of one workspace: its name, what it is for, and its drawing as the person last saved it. There are no
 * versions (ADR 0066): what is saved is what runs.
 *
 * @param revision goes up by one on every change, so a stale tab cannot overwrite a newer drawing
 */
public record Flow(UUID id, UUID workspaceId, String name, String description, FlowGraph graph, long revision,
        Instant createdAt, Instant updatedAt) {

    public static final int MAX_NAME_LENGTH = 60;
    public static final int MAX_DESCRIPTION_LENGTH = 500;

    public Flow {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(workspaceId, "workspaceId");
        name = name(name);
        description = description(description);
        graph = graph == null ? FlowGraph.EMPTY : graph;
    }

    public static Flow create(UUID id, UUID workspaceId, String name, String description, Instant now) {
        return new Flow(id, workspaceId, name, description, FlowGraph.EMPTY, 1, now, now);
    }

    /** The flow with these changes. Saving what is already there changes nothing, so an autosave cannot invent one. */
    public Flow change(String newName, String newDescription, FlowGraph newGraph, Instant now) {
        Flow changed = new Flow(id, workspaceId, newName, newDescription, newGraph, revision + 1, createdAt, now);
        if (changed.name.equals(name) && changed.description.equals(description) && changed.graph.equals(graph)) {
            return this;
        }
        return changed;
    }

    private static String name(String name) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty()) {
            throw new InvalidFlow("name-required", "Give your flow a name.");
        }
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_NAME_LENGTH) {
            throw new InvalidFlow("name-too-long", "Keep the name to " + MAX_NAME_LENGTH + " characters.");
        }
        return trimmed;
    }

    private static String description(String description) {
        String trimmed = description == null ? "" : description.strip();
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_DESCRIPTION_LENGTH) {
            throw new InvalidFlow("description-too-long",
                    "Keep what it does to " + MAX_DESCRIPTION_LENGTH + " characters.");
        }
        return trimmed;
    }
}
