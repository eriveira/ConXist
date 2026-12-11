package com.conxist.flows.domain;

import java.util.UUID;

/**
 * The agent an agent box runs, as the agent is saved when the box runs (ADR 0066). No agent picked yet is allowed in
 * a saved flow, and is a problem.
 */
public record AgentStep(UUID agentId) {

    public static final AgentStep NONE = new AgentStep(null);
}
