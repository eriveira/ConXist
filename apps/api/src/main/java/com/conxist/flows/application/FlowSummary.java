package com.conxist.flows.application;

import java.time.Instant;
import java.util.UUID;
import com.conxist.flows.domain.StartOn;

/**
 * A flow as the list shows it.
 *
 * @param start    how its first start box starts it, or null when it has none
 * @param agents   how many agent boxes it has
 * @param problems how many things to fix before it can run
 */
public record FlowSummary(UUID id, String name, String description, StartOn start, int agents, int problems,
        long revision, Instant updatedAt) {
}
