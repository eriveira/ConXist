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

    /**
     * Puts a file in a folder on the computer ConXist runs on (ADR 0067), inside the folders it allows.
     *
     * @param folder  absolute, ending in {@code /}
     * @param replace true to replace a file of that name, false to keep both ({@code name (2).ext})
     * @return where the file was written, with {@code ~} for the home folder
     * @throws com.conxist.platform.RuleViolation when the folder can't be reached or the name is refused
     */
    String putOnComputer(String folder, String name, byte[] content, boolean replace);

    /** Whether a file of that name is in the folder on this computer now. */
    boolean takenOnComputer(String folder, String name);

    /** Whether a flow can save in this folder on this computer now: it is there, and inside a folder it allows. */
    boolean reachableOnComputer(String folder);
}
