package com.conxist.flows.domain;

import java.util.regex.Pattern;

/** A folder of the workspace's storage as a box names it: relative, no {@code ..}, ending in {@code /}. */
final class Folders {

    static final int MAX_LENGTH = 300;
    static final int MAX_SEGMENT_LENGTH = 255;
    static final int MAX_COMPUTER_LENGTH = 1000;
    /** The storage's own rule: no control, format (invisible or direction-changing) or C1 characters, no backslash. */
    static final Pattern FORBIDDEN = Pattern.compile("[\\p{Cntrl}\\p{Cf}\\u0080-\\u009F\\\\]");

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
        if (path.length() > MAX_LENGTH || FORBIDDEN.matcher(path).find()
                || path.toLowerCase(java.util.Locale.ROOT).startsWith(".conxist/")) {
            throw invalid();
        }
        for (String segment : path.substring(0, path.length() - 1).split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.length() > MAX_SEGMENT_LENGTH) {
                throw invalid();
            }
        }
        return path;
    }

    /** A folder of the computer ConXist runs on (ADR 0067): absolute, no hidden folder, or null when none is picked. */
    static String onComputer(String folder) {
        if (folder == null || folder.isBlank()) {
            return null;
        }
        String path = folder.strip();
        if (!path.endsWith("/")) {
            path = path + "/";
        }
        if (!path.startsWith("/") || path.length() > MAX_COMPUTER_LENGTH || FORBIDDEN.matcher(path).find()
                || path.contains(":")) {
            throw invalid();
        }
        if (path.length() > 1) {
            for (String segment : path.substring(1, path.length() - 1).split("/", -1)) {
                if (segment.isEmpty() || segment.startsWith(".") || segment.length() > MAX_SEGMENT_LENGTH) {
                    throw invalid();
                }
            }
        }
        return path;
    }

    private static InvalidFlow invalid() {
        return new InvalidFlow("folder-invalid", "Pick a folder from the list.");
    }
}
