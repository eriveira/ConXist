package com.conxist.flows.application;

import java.util.List;
import java.util.UUID;
import com.conxist.agents.AgentUsers;
import com.conxist.flows.domain.BoxKind;

/** The flows whose drawing has a box that runs the agent: while one does, the agent can't be deleted. */
public final class FlowsUsingAgents implements AgentUsers {

    private final FlowRepository flows;

    public FlowsUsingAgents(FlowRepository flows) {
        this.flows = flows;
    }

    @Override
    public List<User> using(UUID workspaceId, UUID agentId) {
        return flows.findAll(workspaceId).stream()
                .filter(flow -> flow.draft().boxes().stream().anyMatch(box -> box.kind() == BoxKind.AGENT
                        && agentId.equals(box.agent().agentId())))
                .map(flow -> new User("FLOW", flow.id(), flow.name()))
                .toList();
    }
}
