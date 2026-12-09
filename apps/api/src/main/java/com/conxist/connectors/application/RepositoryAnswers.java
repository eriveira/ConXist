package com.conxist.connectors.application;

import java.util.List;

/**
 * Reads what a repository's MCP server answers (ADR 0053) into what its view shows. Each method throws when the
 * answer is not what the tool returns, so the view says so instead of showing half of it.
 */
public interface RepositoryAnswers {

    List<String> branches(String answer);

    /** A folder's entries, folders first, then by name. */
    List<Entry> folder(String answer);

    /** A file's text, without the line the server puts before it; null for a file that is not text. */
    String file(String answer);

    List<PullSummary> pulls(String answer);

    Pull pull(String answer);

    List<Commit> commits(String answer);

    /** @param folder whether it is a folder; {@code size} is in bytes, 0 for a folder */
    record Entry(String name, String path, boolean folder, long size) {
    }

    /** {@code author} may be empty; times are ISO 8601 as the host gives them, or empty. */
    record PullSummary(int number, String title, String state, String author, String updatedAt) {
    }

    record Pull(int number, String title, String state, String author, String into, String from, String body,
            int additions, int deletions, int changedFiles, String updatedAt) {
    }

    record Commit(String sha, String message, String author, String date) {
    }
}
