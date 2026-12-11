package com.conxist.agents.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What an agent may do in its workspace's own storage (ADR 0037): the storage tools it picked and the folders it picked
 * to read and to write, relative to the workspace's folder and each ending in {@code /}. A write folder can be read
 * too. Whether the workspace still allows each tool and folder is checked when the agent is read and on every call,
 * not here; this checks only the shape.
 */
public record StorageAccess(List<String> tools, List<String> read, List<String> write) {

    /** The storage tools, by the names the workspace ticks them under. */
    public static final Set<String> TOOLS = Set.of("list_files", "read_file", "write_file", "delete_file");
    public static final int MAX_FOLDERS = 20;
    public static final int MAX_FOLDER_LENGTH = 901;
    public static final StorageAccess NONE = new StorageAccess(List.of(), List.of(), List.of());

    public StorageAccess {
        tools = distinct(tools);
        if (!TOOLS.containsAll(tools)) {
            throw invalid();
        }
        read = folders(read);
        write = folders(write);
    }

    /** True when the agent picked no storage tool: it reaches nothing there. */
    public boolean picksNoTool() {
        return tools.isEmpty();
    }

    /** Every folder it may read: its read folders, then its write folders. */
    public List<String> readable() {
        List<String> all = new ArrayList<>(read);
        write.stream().filter(folder -> !all.contains(folder)).forEach(all::add);
        return List.copyOf(all);
    }

    private static List<String> folders(List<String> values) {
        List<String> folders = distinct(values);
        if (folders.size() > MAX_FOLDERS) {
            throw new InvalidAgent("too-many-folders", "An agent can pick up to " + MAX_FOLDERS + " folders of each kind.");
        }
        for (String folder : folders) {
            if (folder.length() < 2 || folder.length() > MAX_FOLDER_LENGTH || !folder.endsWith("/")
                    || folder.startsWith("/") || folder.contains("\\") || List.of(folder.split("/")).stream()
                            .anyMatch(segment -> segment.isEmpty() || segment.equals(".") || segment.equals(".."))) {
                throw invalid();
            }
        }
        return folders;
    }

    private static List<String> distinct(List<String> values) {
        if (values == null) {
            return List.of();
        }
        if (values.stream().anyMatch(value -> value == null)) {
            throw invalid();
        }
        return List.copyOf(new LinkedHashSet<>(values));
    }

    private static InvalidAgent invalid() {
        return new InvalidAgent("invalid", "Some fields are missing or not valid.");
    }
}
