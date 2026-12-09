package com.conxist.flows.domain;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * One run of a flow (ADR 0054), with the drawing it ran, so it still shows on the canvas after the flow changes.
 *
 * @param labels what each box was called when the run started, by box id
 * @param ranOn  what the run ran on, such as the newest meeting's title (customer data); null until a source read it
 */
public record FlowRun(UUID id, UUID workspaceId, UUID flowId, RunStatus status, String startedBy, Instant startedAt,
        Instant endedAt, FlowGraph graph, Map<String, String> labels, String ranOn) {

    public static final String BY_HAND = "BY_HAND";

    public FlowRun {
        labels = Map.copyOf(labels);
    }
}
