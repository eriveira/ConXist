package com.conxist.agents.application;

import java.util.List;
import java.util.UUID;

/**
 * What uses an agent of the workspace: flows that run it (ADR 0043), through {@link com.conxist.agents.AgentUsers}, so
 * deleting an agent they run is refused without changing the delete itself.
 */
@FunctionalInterface
public interface AgentUses {

    List<AgentUse> of(UUID workspaceId, UUID agentId);

    /** Nothing uses any agent. */
    static AgentUses none() {
        return (workspaceId, agentId) -> List.of();
    }
}
