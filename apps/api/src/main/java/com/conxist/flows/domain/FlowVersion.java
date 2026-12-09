package com.conxist.flows.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A published version of a flow (ADR 0057): the drawing as it was published, numbered from 1. The newest is live.
 *
 * @param note what the person said changed; may be empty
 */
public record FlowVersion(UUID flowId, UUID workspaceId, int number, FlowGraph graph, String note, Instant publishedAt) {

    public static final int MAX_NOTE_LENGTH = 200;

    public FlowVersion {
        Objects.requireNonNull(flowId, "flowId");
        Objects.requireNonNull(workspaceId, "workspaceId");
        Objects.requireNonNull(graph, "graph");
        if (number < 1) {
            throw new IllegalArgumentException("A version is numbered from 1");
        }
        note = note == null ? "" : note.strip();
        if (note.codePointCount(0, note.length()) > MAX_NOTE_LENGTH) {
            throw new InvalidFlow("version-note-too-long", "Keep what changed to " + MAX_NOTE_LENGTH + " characters.");
        }
    }
}
