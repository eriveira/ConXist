package com.conxist.agents;

/**
 * Whether the current workspace still lets agents use a storage tool and reach a folder of its own storage (ADR 0037),
 * answered by the module that keeps the storage. What it no longer allows shows as a problem on the agent's draft.
 */
public interface AgentStorage {

    /** Whether the workspace has storage and lets agents use this tool, such as {@code read_file}. */
    boolean allowsTool(String tool);

    /** Whether the folder lies in one the workspace lets agents reach; to write, in one it lets them write to. */
    boolean reaches(String folder, boolean write);

    /** For a workspace without storage. */
    static AgentStorage none() {
        return new AgentStorage() {
            @Override
            public boolean allowsTool(String tool) {
                return false;
            }

            @Override
            public boolean reaches(String folder, boolean write) {
                return false;
            }
        };
    }
}
