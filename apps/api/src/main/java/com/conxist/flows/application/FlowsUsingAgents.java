package com.conxist.flows.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.agents.AgentUsers;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowVersion;

/**
 * The flows whose draft or live version has a box that runs the agent: while one does, the agent can't be deleted
 * (ADR 0057: a live version runs whatever its draft says).
 */
public final class FlowsUsingAgents implements AgentUsers {

    private final FlowRepository flows;
    private final FlowVersionRepository versions;

    public FlowsUsingAgents(FlowRepository flows, FlowVersionRepository versions) {
        this.flows = flows;
        this.versions = versions;
    }

    @Override
    public List<User> using(UUID workspaceId, UUID agentId) {
        Map<UUID, FlowVersion> live = versions.live(workspaceId);
        return flows.findAll(workspaceId).stream()
                .filter(flow -> runs(flow.draft(), agentId)
                        || (live.containsKey(flow.id()) && runs(live.get(flow.id()).graph(), agentId)))
                .map(flow -> new User("FLOW", flow.id(), flow.name()))
                .toList();
    }

    private static boolean runs(FlowGraph graph, UUID agentId) {
        return graph.boxes().stream().anyMatch(box -> box.kind() == BoxKind.AGENT
                && agentId.equals(box.agent().agentId()));
    }
}
