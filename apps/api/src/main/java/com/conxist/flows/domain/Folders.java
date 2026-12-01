package com.conxist.flows.domain;

import java.util.regex.Pattern;

/** A folder of the workspace's storage as a box names it: relative, no {@code ..}, ending in {@code /}. */
final class Folders {

    static final int MAX_LENGTH = 300;
    private static final Pattern SAFE = Pattern.compile("[^\\p{Cntrl}\\\\]+/");

    private Folders() {
    }

    /** The folder, or null when none is picked. */
    static String optional(String folder) {
        if (folder == null || folder.isBlank()) {
            return null;
        }
        String path = folder.strip();
        if (!path.endsWith("/")) {
            path = path + "/";
        }
        if (path.length() > MAX_LENGTH || path.startsWith("/") || !SAFE.matcher(path).matches()
                || ("/" + path).contains("/../") || ("/" + path).contains("/./") || path.contains("//")
                || path.startsWith(".conxist/")) {
            throw new InvalidFlow("folder-invalid", "Pick a folder from the list.");
        }
        return path;
    }
}
