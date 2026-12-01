package com.conxist.flows.domain;

import java.util.UUID;

/**
 * The agent an agent box runs, at a published version it stays on until a person moves it (decided 2026-11-20). No
 * agent picked yet is allowed in a draft, and is a problem.
 */
public record AgentStep(UUID agentId, int version) {

    public static final AgentStep NONE = new AgentStep(null, 0);

    public AgentStep {
        if (agentId == null) {
            version = 0;
        } else if (version < 1) {
            throw new InvalidFlow("version-invalid", "Pick a published version of the agent.");
        }
    }
}
