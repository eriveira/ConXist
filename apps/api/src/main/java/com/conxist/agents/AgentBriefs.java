package com.conxist.agents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lets another module read an agent of the current workspace as a run needs it. */
public interface AgentBriefs {

    /** The agent as it is saved now (ADR 0066); empty when it is not an agent of the current workspace. */
    Optional<AgentBrief> find(UUID agentId);

    /**
     * The names of the current workspace's agents that run on this model, archived ones left out, by name. Settings
     * keeps such a model allowed (ADR 0014).
     */
    List<String> usingModel(String provider, String model);

    /**
     * Every use of an MCP server's tool by the current workspace's agents, archived agents too: a server or tool in use
     * can't be removed (ADR 0017).
     */
    List<McpToolUse> mcpToolUses();

    /**
     * Every agent of the current workspace that uses its storage (ADR 0037), archived agents too: a storage tool or
     * folder in use can't be taken away.
     */
    List<StorageUse> storageUses();

    /** @param archived whether the agent is archived */
    record McpToolUse(UUID serverId, String tool, UUID agentId, String agentName, boolean archived) {
    }

    /** @param archived whether the agent is archived */
    record StorageUse(UUID agentId, String agentName, boolean archived, List<String> tools,
            List<String> read, List<String> write) {

        public StorageUse {
            tools = List.copyOf(tools);
            read = List.copyOf(read);
            write = List.copyOf(write);
        }
    }

}
