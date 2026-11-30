package com.conxist.agents.application;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.agents.ConxistTools;
import com.conxist.agents.domain.AgentTool;
import com.conxist.agents.domain.ToolSwitch;
import com.conxist.platform.Conflict;

/**
 * Settings › ConXist tools (ADR 0040): whether agents may pick each of ConXist's own tools and whether Tuga reads with
 * it. A tool an agent uses, in a draft or a live version, archived ones too, stays on for agents until it is taken off
 * them.
 */
public final class SwitchConxistTools implements ConxistTools {

    private final AgentBook book;
    private final ToolSwitchesRepository switches;
    private final ListToolUses uses;

    public SwitchConxistTools(AgentBook book, ToolSwitchesRepository switches, ListToolUses uses) {
        this.book = book;
        this.switches = switches;
        this.uses = uses;
    }

    /** One tool with its switches. */
    public record SwitchView(AgentTool tool, String toolName, boolean readOnly, boolean agents, boolean tuga) {
    }

    public List<SwitchView> view() {
        Map<AgentTool, ToolSwitch> saved = switches.find(book.workspaceId());
        return Arrays.stream(AgentTool.values()).map(tool -> {
            ToolSwitch value = saved.getOrDefault(tool, ToolSwitch.ON);
            return new SwitchView(tool, tool.toolName(), tool.readOnly(), value.agents(), value.tuga());
        }).toList();
    }

    /** Sets one tool's switches. Only turning it off for agents is checked, in the same unit of work as the save. */
    public List<SwitchView> set(AgentTool tool, ToolSwitch value) {
        book.inTransaction(() -> {
            UUID workspaceId = book.workspaceId();
            boolean wasOn = switches.find(workspaceId).getOrDefault(tool, ToolSwitch.ON).agents();
            if (wasOn && !value.agents()) {
                List<String> users = uses.list().stream().filter(use -> use.tool() == tool)
                        .map(ListToolUses.ToolUse::agentName).distinct().toList();
                if (!users.isEmpty()) {
                    throw new Conflict("conxist-tool.in-use", String.join(", ", users) + (users.size() == 1 ? " uses" : " use")
                            + " this tool, so it stays on for agents. Take it off "
                            + (users.size() == 1 ? "that agent" : "those agents") + " first.");
                }
            }
            switches.save(workspaceId, tool, value, book.clock().instant());
            return null;
        });
        return view();
    }

    @Override
    public List<String> forTuga() {
        Map<AgentTool, ToolSwitch> saved = switches.find(book.workspaceId());
        return Arrays.stream(AgentTool.values()).filter(tool -> saved.getOrDefault(tool, ToolSwitch.ON).tuga())
                .map(AgentTool::toolName).toList();
    }
}
