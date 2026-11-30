package com.conxist.agents.application;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.conxist.agents.domain.Agent;
import com.conxist.agents.domain.AgentStatus;
import com.conxist.agents.domain.AgentTool;

/**
 * Which of the current workspace's agents use each of ConXist's own tools, in a draft or a live version, archived
 * agents too, for Settings › ConXist tools (ADR 0038).
 */
public final class ListToolUses {

    private final AgentBook book;

    public ListToolUses(AgentBook book) {
        this.book = book;
    }

    /** Whether the agent uses the tool in its draft, its live version or both. */
    public enum Where { DRAFT, LIVE, BOTH }

    /** @param tool the tool's id, such as {@code GET_TRANSCRIPT} */
    public record ToolUse(AgentTool tool, UUID agentId, String agentName, Where where, boolean archived) {
    }

    public List<ToolUse> list() {
        UUID workspaceId = book.workspaceId();
        List<ToolUse> uses = new ArrayList<>();
        for (Agent agent : book.agents().findAll(workspaceId)) {
            List<AgentTool> live = agent.publishedVersion() > 0 ? book.agents()
                    .version(workspaceId, agent.id(), agent.publishedVersion())
                    .map(version -> version.definition().tools()).orElse(List.of()) : List.of();
            Set<AgentTool> tools = new LinkedHashSet<>(agent.draft().tools());
            tools.addAll(live);
            for (AgentTool tool : tools) {
                boolean inDraft = agent.draft().tools().contains(tool);
                boolean inLive = live.contains(tool);
                uses.add(new ToolUse(tool, agent.id(), agent.draft().name(),
                        inDraft && inLive ? Where.BOTH : inDraft ? Where.DRAFT : Where.LIVE,
                        agent.status() == AgentStatus.ARCHIVED));
            }
        }
        return List.copyOf(uses);
    }
}
