package com.conxist.flows.domain;

import java.util.regex.Pattern;

/**
 * Where a Save to a folder box keeps the answer it gets: a folder agents may write to, a file name that may hold
 * {@code {date}}, {@code {time}}, {@code {flow}} and {@code {meeting}}, and what to do when the name is taken.
 *
 * @param folder relative to the workspace's storage folder, ending in {@code /}; null until one is picked
 */
public record SaveSettings(String folder, String fileName, IfTaken ifTaken) {

    public enum IfTaken {
        KEEP_BOTH, REPLACE
    }

    public static final String DEFAULT_FILE_NAME = "{date} {meeting}.md";
    public static final int MAX_FILE_NAME_LENGTH = 120;
    private static final Pattern NAME = Pattern.compile("[^\\p{Cntrl}/\\\\]+");

    public static final SaveSettings EMPTY = new SaveSettings(null, DEFAULT_FILE_NAME, IfTaken.KEEP_BOTH);

    public SaveSettings {
        folder = Folders.optional(folder);
        fileName = fileName == null || fileName.isBlank() ? DEFAULT_FILE_NAME : fileName.strip();
        if (fileName.length() > MAX_FILE_NAME_LENGTH || !NAME.matcher(fileName).matches() || fileName.startsWith(".")) {
            throw new InvalidFlow("file-name-invalid",
                    "Use a file name of up to " + MAX_FILE_NAME_LENGTH + " characters, without / or \\.");
        }
        ifTaken = ifTaken == null ? IfTaken.KEEP_BOTH : ifTaken;
    }
}
