package com.conxist.flows.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowProblem;

/**
 * A flow as its page shows it: the drawing and what to fix before it can run.
 */
public record FlowView(UUID id, String name, String description, FlowGraph graph, long revision,
        List<FlowProblem> problems, Instant createdAt, Instant updatedAt) {

    public FlowView {
        problems = List.copyOf(problems);
    }
}
