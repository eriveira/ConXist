package com.conxist.flows.domain;

import java.util.regex.Pattern;

/**
 * What a source box reads from a repository of a connection that plays Repository (ADR 0068): its pull requests, or
 * the commits of a branch. The repository is picked in the box, so a box added from the Add menu has none yet
 * ({@link FlowProblem#REPOSITORY_NOT_PICKED}). Whether the connection still reads it is checked when the flow runs.
 *
 * @param name   {@code owner/name}, or null while none is picked
 * @param branch for commits, the branch read, or null for the repository's own; none for pull requests
 */
public record RepositoryRead(String name, Reads reads, String branch) {

    public enum Reads {
        PULL_REQUESTS, COMMITS
    }

    /** The shape of a repository and a branch the code hosts allow; the host checks again when the flow reads them. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}");
    private static final Pattern BRANCH = Pattern.compile("[A-Za-z0-9._/-]{1,255}");

    public static final RepositoryRead NOT_PICKED = new RepositoryRead(null, Reads.PULL_REQUESTS, null);

    public RepositoryRead {
        name = name == null || name.isBlank() ? null : name.strip();
        reads = reads == null ? Reads.PULL_REQUESTS : reads;
        branch = reads == Reads.COMMITS && branch != null && !branch.isBlank() ? branch.strip() : null;
        if (name != null && (!NAME.matcher(name).matches() || name.contains(".."))) {
            throw new InvalidFlow("repository-invalid", "Pick a repository from the list.");
        }
        if (branch != null && (!BRANCH.matcher(branch).matches() || branch.contains("..") || branch.startsWith("/")
                || branch.endsWith("/"))) {
            throw new InvalidFlow("branch-invalid", "Pick a branch from the list.");
        }
    }
}
