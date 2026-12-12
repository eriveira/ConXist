package com.conxist.connectors.application;

import java.util.List;
import java.util.Optional;

/**
 * The disk of the computer ConXist runs on (ADR 0067). Paths are absolute and end in {@code /} for folders. It never
 * follows a link to a file and never lists one.
 */
public interface ComputerDisk {

    /** The folder's real path, ending in {@code /}, when it is a folder that exists; empty otherwise. */
    Optional<String> realFolder(String folder);

    /** What sits right in a folder, by name, links left out. */
    Listing list(String folder);

    record Listing(List<String> folders, List<String> files) {

        public Listing {
            folders = List.copyOf(folders);
            files = List.copyOf(files);
        }
    }

    /** Makes one folder in a parent that exists; fails when the name is taken. */
    void createFolder(String parent, String name);

    /** Whether anything of that name is in the folder. */
    boolean exists(String folder, String name);

    /** Writes the file; {@code replace} false fails when the name is taken. */
    void write(String folder, String name, byte[] content, boolean replace);

    /** Why a disk call failed, in words a person can act on. */
    final class DiskFailure extends RuntimeException {

        public DiskFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
