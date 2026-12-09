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
 * @param liveVersion its live version's number; 0 when never published (ADR 0058)
 * @param changed  whether its draft does other work than the live version
 */
public record FlowSummary(UUID id, String name, String description, FlowRuns.On runs, int sources, int agents, int problems,
        int liveVersion, boolean changed, long revision, Instant updatedAt) {
}
