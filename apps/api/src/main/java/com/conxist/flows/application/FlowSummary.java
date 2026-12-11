package com.conxist.flows.application;

import java.time.Instant;
import java.util.UUID;
import com.conxist.flows.domain.FlowRuns;

/**
 * A flow as the list shows it.
 *
 * @param runs     when it runs
 * @param sources  how many source boxes it has
 * @param agents   how many agent boxes it has
 * @param problems how many things to fix before it can run
 */
public record FlowSummary(UUID id, String name, String description, FlowRuns.On runs, int sources, int agents, int problems,
        long revision, Instant updatedAt) {
}
