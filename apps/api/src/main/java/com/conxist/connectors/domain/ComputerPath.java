package com.conxist.connectors.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A folder on the computer ConXist runs on, as a person picks it in "Choose where to save" (ADR 0067): an absolute path
 * ending in {@code /}, with no {@code .} or {@code ..} and no hidden folder in it, and a new folder's or a file's name.
 * Where the folder really is, and whether it lies inside a folder the computer allows, is checked on the disk itself.
 */
public final class ComputerPath {

    public static final int MAX_LENGTH = 1000;
    public static final int MAX_NAME_LENGTH = 255;
    /** No control, format (invisible or direction-changing) or C1 characters, no backslash or colon. */
    private static final Pattern FORBIDDEN = Pattern.compile("[\\p{Cntrl}\\p{Cf}\\u0080-\\u009F\\\\:]");

    private ComputerPath() {
    }

    /** The folder as an absolute path ending in {@code /}. */
    public static String folder(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid();
        }
        String path = raw.strip();
        if (!path.startsWith("/") || path.length() > MAX_LENGTH || FORBIDDEN.matcher(path).find()) {
            throw invalid();
        }
        if (!path.endsWith("/")) {
            path = path + "/";
        }
        if (path.equals("/")) {
            return path;
        }
        for (String segment : path.substring(1, path.length() - 1).split("/", -1)) {
            if (segment.isEmpty() || segment.startsWith(".") || segment.length() > MAX_NAME_LENGTH) {
                throw invalid();
            }
        }
        return path;
    }

    /** A new folder's or a file's name: no {@code /}, not hidden, not too long. */
    public static String name(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH || name.startsWith(".") || name.contains("/")
                || FORBIDDEN.matcher(name).find()) {
            throw new InvalidStorage("computer-name-invalid",
                    "Use a name of up to " + MAX_NAME_LENGTH + " characters, without / or \\, that doesn't start with a dot.");
        }
        return name;
    }

    /** True when the folder is the allowed folder or lies inside it; both end in {@code /}. */
    public static boolean within(String folder, String allowed) {
        return folder.startsWith(allowed);
    }

    /** True when this name is one people don't pick: hidden ones. */
    public static boolean hidden(String name) {
        return name.startsWith(".") || name.toLowerCase(Locale.ROOT).equals("$recycle.bin");
    }

    private static InvalidStorage invalid() {
        return new InvalidStorage("computer-folder-invalid", "Choose a folder from the list.");
    }
}
