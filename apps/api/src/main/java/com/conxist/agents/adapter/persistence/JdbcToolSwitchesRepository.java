package com.conxist.agents.adapter.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import com.conxist.agents.application.ToolSwitchesRepository;
import com.conxist.agents.domain.AgentTool;
import com.conxist.agents.domain.ToolSwitch;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The switches on ConXist's own tools (ADR 0040), in {@code conxist_tool_switches}. */
@Repository
class JdbcToolSwitchesRepository implements ToolSwitchesRepository {

    private final JdbcClient jdbc;

    JdbcToolSwitchesRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<AgentTool, ToolSwitch> find(UUID workspaceId) {
        Map<AgentTool, ToolSwitch> switches = new EnumMap<>(AgentTool.class);
        jdbc.sql("select tool, for_agents, for_tuga from conxist_tool_switches where workspace_id = :workspaceId")
                .param("workspaceId", workspaceId)
                .query(row -> {
                    // A tool ConXist no longer has is left out.
                    for (AgentTool tool : AgentTool.values()) {
                        if (tool.name().equals(row.getString("tool"))) {
                            switches.put(tool, new ToolSwitch(row.getBoolean("for_agents"), row.getBoolean("for_tuga")));
                        }
                    }
                });
        return switches;
    }

    @Override
    public void save(UUID workspaceId, AgentTool tool, ToolSwitch value, Instant at) {
        jdbc.sql("""
                insert into conxist_tool_switches (workspace_id, tool, for_agents, for_tuga, updated_at)
                values (:workspaceId, :tool, :agents, :tuga, :at)
                on conflict (workspace_id, tool) do update set for_agents = excluded.for_agents,
                    for_tuga = excluded.for_tuga, updated_at = excluded.updated_at
                """)
                .param("workspaceId", workspaceId)
                .param("tool", tool.name())
                .param("agents", value.agents())
                .param("tuga", value.tuga())
                .param("at", Timestamp.from(at))
                .update();
    }
}
