package com.conxist.agents;

import java.util.List;
import java.util.UUID;

/**
 * Another module that uses agents, such as flows (ADR 0043). While it uses an agent, the agent can't be deleted; the
 * delete dialog names and links each use.
 */
public interface AgentUsers {

    List<User> using(UUID workspaceId, UUID agentId);

    /** @param kind FLOW, so the app knows where to link */
    record User(String kind, UUID id, String name) {
    }
}
