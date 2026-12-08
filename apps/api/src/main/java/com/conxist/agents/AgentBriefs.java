package com.conxist.agents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lets another module read an agent of the current workspace as a run needs it. */
public interface AgentBriefs {

    /** The agent's current draft; empty when it is not an agent of the current workspace. */
    Optional<AgentBrief> draft(UUID agentId);

    /**
     * A published version of the agent, as a flow runs it (ADR 0054); empty when the agent or that version is not in
     * the current workspace. Its problems are checked again now, so a tool switched off since it was published shows.
     */
    Optional<AgentBrief> version(UUID agentId, int version);

    /**
     * The names of the current workspace's agents whose draft runs on this model, archived ones left out, by name. Settings
     * keeps such a model allowed (ADR 0014).
     */
    List<String> usingModel(String provider, String model);

    /**
     * Every use of an MCP server's tool by the current workspace's agents, in a draft or a live version, archived agents
     * too: a server or tool in use can't be removed (ADR 0017).
     */
    List<McpToolUse> mcpToolUses();

    /**
     * Every agent of the current workspace that uses its storage (ADR 0037), once for its draft and once for its live
     * version when that uses it too, archived agents too: a storage tool or folder in use can't be taken away.
     */
    List<StorageUse> storageUses();

    /**
     * @param where    DRAFT, LIVE or BOTH
     * @param archived whether the agent is archived
     */
    record McpToolUse(UUID serverId, String tool, UUID agentId, String agentName, String where, boolean archived) {
    }

    /**
     * @param where    DRAFT or LIVE
     * @param archived whether the agent is archived
     */
    record StorageUse(UUID agentId, String agentName, String where, boolean archived, List<String> tools,
            List<String> read, List<String> write) {

        public StorageUse {
            tools = List.copyOf(tools);
            read = List.copyOf(read);
            write = List.copyOf(write);
        }
    }

}
