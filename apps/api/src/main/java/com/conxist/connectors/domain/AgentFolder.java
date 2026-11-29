package com.conxist.connectors.domain;

/**
 * A folder of the workspace's own storage that agents may reach (ADR 0037): the most any agent gets. Its path is
 * relative to {@code {folder}{workspace}/} and ends in {@code /}; what is inside it is reached too. Agents may write
 * in it only when {@code writable}.
 */
public record AgentFolder(String path, boolean writable) {

    /** Whether the path (a folder ending in {@code /}, or a file) is this folder or inside it. */
    public boolean holds(String path) {
        return path.startsWith(this.path);
    }
}
