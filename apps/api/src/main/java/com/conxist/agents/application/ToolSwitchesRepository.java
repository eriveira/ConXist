package com.conxist.agents.application;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import com.conxist.agents.domain.AgentTool;
import com.conxist.agents.domain.ToolSwitch;

/** The switches a workspace set on ConXist's own tools (ADR 0040); a tool without any is on for agents and Tuga. */
public interface ToolSwitchesRepository {

    Map<AgentTool, ToolSwitch> find(UUID workspaceId);

    void save(UUID workspaceId, AgentTool tool, ToolSwitch value, Instant at);
}
