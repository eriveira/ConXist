package com.conxist.connectors.domain;

import java.util.regex.Pattern;

/**
 * A place in a workspace's own folder of its storage, as the storage explorer names it (ADR 0036): relative to
 * {@code {folder}{workspace}/}, segments split by {@code /}. It can never step outside that folder: no {@code ..},
 * {@code .}, empty segment, leading {@code /}, backslash or control character. ConXist's own folder,
 * {@code .conxist/}, kept for memories and knowledge, and its check files can be read but not written.
 */
public final class StoragePath {

    /** ConXist's own folder in a workspace's storage, for memories and knowledge (ADR 0036). */
    public static final String RESERVED_FOLDER = ".conxist/";
    /** The test file a storage check writes and removes (ADR 0033); a listing leaves it out. */
    public static final String CHECK_FILE_PREFIX = ".conxist-check-";
    public static final int MAX_LENGTH = 900;
    public static final int MAX_NAME_LENGTH = 255;
    private static final Pattern FORBIDDEN = Pattern.compile("[\\p{Cntrl}\\p{Cf}\\u0080-\\u009F\\\\]");

    private StoragePath() {
    }

    /** A folder: empty for the workspace's folder itself, else segments each ending in {@code /}. */
    public static String folder(String raw) {
        String path = raw == null ? "" : raw;
        if (path.isEmpty()) {
            return "";
        }
        String folder = path.endsWith("/") ? path : path + "/";
        check(folder.substring(0, folder.length() - 1));
        return folder;
    }

    /** A file: segments, the last one its name. */
    public static String file(String raw) {
        if (raw == null || raw.isEmpty() || raw.endsWith("/")) {
            throw invalid();
        }
        check(raw);
        return raw;
    }

    /** A file name a person gives, such as an upload's: one segment. */
    public static String name(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.contains("/") || name.length() > MAX_NAME_LENGTH) {
            throw new InvalidStorage("file-name", "Give the file a name without slashes, up to 255 characters.");
        }
        check(name);
        return name;
    }

    /** The last segment of a path. */
    public static String nameOf(String path) {
        String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return trimmed.substring(trimmed.lastIndexOf('/') + 1);
    }

    /** True for ConXist's own folder and what is in it, and for its check files: they are never written here. */
    public static boolean reserved(String path) {
        return path.startsWith(RESERVED_FOLDER) || path.equals(RESERVED_FOLDER.substring(0, RESERVED_FOLDER.length() - 1))
                || nameOf(path).startsWith(CHECK_FILE_PREFIX);
    }

    private static void check(String path) {
        if (path.length() > MAX_LENGTH || path.startsWith("/") || FORBIDDEN.matcher(path).find()) {
            throw invalid();
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.length() > MAX_NAME_LENGTH) {
                throw invalid();
            }
        }
    }

    private static InvalidStorage invalid() {
        return new InvalidStorage("path", "That place isn't in this workspace's folder.");
    }
}
