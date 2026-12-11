package com.conxist.agents.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.conxist.agents.domain.Agent;
import com.conxist.agents.domain.AgentStatus;
import com.conxist.agents.domain.AgentTool;

/**
 * Which of the current workspace's agents use each of ConXist's own tools, archived agents too, for Settings ›
 * ConXist tools (ADR 0038).
 */
public final class ListToolUses {

    private final AgentBook book;

    public ListToolUses(AgentBook book) {
        this.book = book;
    }

    /** @param tool the tool's id, such as {@code GET_TRANSCRIPT} */
    public record ToolUse(AgentTool tool, UUID agentId, String agentName, boolean archived) {
    }

    public List<ToolUse> list() {
        List<ToolUse> uses = new ArrayList<>();
        for (Agent agent : book.agents().findAll(book.workspaceId())) {
            for (AgentTool tool : agent.definition().tools()) {
                uses.add(new ToolUse(tool, agent.id(), agent.definition().name(),
                        agent.status() == AgentStatus.ARCHIVED));
            }
        }
        return List.copyOf(uses);
    }
}
