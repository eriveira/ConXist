package com.conxist.flows.domain;

/**
 * Where a Save to a folder box keeps the answer it gets: a folder of the workspace's storage or of the computer ConXist
 * runs on (ADR 0067), a file name that may hold {@code {date}}, {@code {time}}, {@code {flow}} and {@code {meeting}},
 * and what to do when the name is taken.
 *
 * @param folder relative to the workspace's storage folder, or absolute on the computer, ending in {@code /}; null
 *               until one is picked
 * @param place  where the folder is; the workspace's storage unless said
 */
public record SaveSettings(String folder, String fileName, IfTaken ifTaken, Place place) {

    public enum IfTaken {
        KEEP_BOTH, REPLACE
    }

    /** The workspace's storage (its R2 bucket, else ConXist's), or a folder of the computer ConXist runs on. */
    public enum Place {
        STORAGE, COMPUTER
    }

    public static final String DEFAULT_FILE_NAME = "{date} {meeting}.md";
    public static final int MAX_FILE_NAME_LENGTH = 120;

    public static final SaveSettings EMPTY = new SaveSettings(null, DEFAULT_FILE_NAME, IfTaken.KEEP_BOTH);

    public SaveSettings(String folder, String fileName, IfTaken ifTaken) {
        this(folder, fileName, ifTaken, Place.STORAGE);
    }

    public SaveSettings {
        place = place == null ? Place.STORAGE : place;
        folder = place == Place.COMPUTER ? Folders.onComputer(folder) : Folders.optional(folder);
        fileName = fileName == null || fileName.isBlank() ? DEFAULT_FILE_NAME : fileName.strip();
        if (fileName.length() > MAX_FILE_NAME_LENGTH || Folders.FORBIDDEN.matcher(fileName).find()
                || fileName.contains("/") || fileName.startsWith(".")) {
            throw new InvalidFlow("file-name-invalid",
                    "Use a file name of up to " + MAX_FILE_NAME_LENGTH + " characters, without / or \\.");
        }
        ifTaken = ifTaken == null ? IfTaken.KEEP_BOTH : ifTaken;
    }
}
