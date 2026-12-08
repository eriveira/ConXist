package com.conxist.connectors;

/**
 * Puts a file in a folder of the current workspace's own storage (its bucket when it connected one, else ConXist's own
 * storage), for a module that saves what it made, such as a flow's Save box (ADR 0054). Never in ConXist's own
 * {@code .conxist/} folder, and never over a file a source's document holds.
 */
public interface FolderFiles {

    /**
     * @param folder  relative to the workspace's folder, ending in {@code /}
     * @param name    the file's name
     * @param replace true to replace a file of that name, false to keep both ({@code name (2).ext})
     * @return the path the file was written at, relative to the workspace's folder
     * @throws com.conxist.platform.RuleViolation when the place or the file is refused, with a stable code
     */
    String put(String folder, String name, byte[] content, boolean replace);

    /** Whether a file of that name is in the folder now. */
    boolean taken(String folder, String name);
}
