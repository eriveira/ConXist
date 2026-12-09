package com.conxist.flows.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowProblem;

/**
 * A flow as its page shows it: the drawing, what to fix before it can run, and its live version (ADR 0057).
 *
 * @param liveVersion the number of the live version; 0 when the flow was never published
 * @param live        the live version's drawing, to show what the draft changed; null when never published
 * @param changed     whether the draft does other work than the live version (always, when never published)
 */
public record FlowView(UUID id, String name, String description, FlowGraph draft, long revision,
        List<FlowProblem> problems, int liveVersion, FlowGraph live, boolean changed, Instant createdAt,
        Instant updatedAt) {

    public FlowView {
        problems = List.copyOf(problems);
    }
}
