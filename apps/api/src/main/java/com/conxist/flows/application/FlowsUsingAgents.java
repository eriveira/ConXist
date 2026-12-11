package com.conxist.flows.application;

import java.util.List;
import java.util.UUID;
import com.conxist.agents.AgentUsers;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.FlowGraph;

/** The flows with a box that runs the agent: while one does, the agent can't be deleted (ADR 0043). */
public final class FlowsUsingAgents implements AgentUsers {

    private final FlowRepository flows;

    public FlowsUsingAgents(FlowRepository flows) {
        this.flows = flows;
    }

    @Override
    public List<User> using(UUID workspaceId, UUID agentId) {
        return flows.findAll(workspaceId).stream()
                .filter(flow -> runs(flow.graph(), agentId))
                .map(flow -> new User("FLOW", flow.id(), flow.name()))
                .toList();
    }

    private static boolean runs(FlowGraph graph, UUID agentId) {
        return graph.boxes().stream().anyMatch(box -> box.kind() == BoxKind.AGENT
                && agentId.equals(box.agent().agentId()));
    }
}
