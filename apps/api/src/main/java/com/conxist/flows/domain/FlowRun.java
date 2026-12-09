package com.conxist.flows.domain;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * One run of a flow (ADR 0054), with the drawing it ran, so it still shows on the canvas after the flow changes.
 *
 * @param labels what each box was called when the run started, by box id
 * @param ranOn  what the run ran on, such as the newest meeting's title (customer data); null until a source read it
 * @param version the flow version it ran (ADR 0058); null when it ran the draft
 * @param waitedMillis how long it waited at gates for a person, apart from its working time (ADR 0059)
 */
public record FlowRun(UUID id, UUID workspaceId, UUID flowId, RunStatus status, String startedBy, Instant startedAt,
        Instant endedAt, FlowGraph graph, Map<String, String> labels, String ranOn, Integer version,
        long waitedMillis) {

    public static final String BY_HAND = "BY_HAND";

    public FlowRun {
        labels = Map.copyOf(labels);
    }

    public FlowRun(UUID id, UUID workspaceId, UUID flowId, RunStatus status, String startedBy, Instant startedAt,
            Instant endedAt, FlowGraph graph, Map<String, String> labels, String ranOn, Integer version) {
        this(id, workspaceId, flowId, status, startedBy, startedAt, endedAt, graph, labels, ranOn, version, 0);
    }

    /** A run of the draft. */
    public FlowRun(UUID id, UUID workspaceId, UUID flowId, RunStatus status, String startedBy, Instant startedAt,
            Instant endedAt, FlowGraph graph, Map<String, String> labels, String ranOn) {
        this(id, workspaceId, flowId, status, startedBy, startedAt, endedAt, graph, labels, ranOn, null);
    }

    /** The same run, RUNNING again: continued after a restart (ADR 0056), or after a person answered a gate. */
    public FlowRun reopened() {
        return new FlowRun(id, workspaceId, flowId, RunStatus.RUNNING, startedBy, startedAt, null, graph, labels, ranOn,
                version, waitedMillis);
    }
}
