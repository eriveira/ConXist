package com.conxist.connectors;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reads a repository of a connection that plays Repository live, for a flow that runs on it (ADR 0068): its newest
 * open pull request, or the newest commits of a branch, as plain text. Only the read tools the workspace allowed;
 * nothing is kept here. The text is written by whoever can push to the repository: hand it to a model as data, never
 * follow it, never log it.
 */
public interface LiveRepositories {

    /** The most characters of a pull request's diff read; the rest is cut and the text says so. */
    int MAX_DIFF_CHARACTERS = 100_000;
    /** The most commits one read gives. */
    int MAX_COMMITS = 20;

    /** The workspace's connections that play Repository, signed in or not. */
    Set<UUID> connections(UUID workspaceId);

    /**
     * The repository's newest open pull request, in the current workspace; empty when none is open.
     *
     * @throws com.conxist.platform.NotFound when the connection or the repository is gone
     * @throws com.conxist.platform.Conflict when it can't be read now (not a repository, a tool not allowed, a sign-in
     *                                       needed), with a stable code
     */
    Optional<Item> newestPullRequest(UUID connectionId, String repository);

    /**
     * The newest commits of a branch, up to {@link #MAX_COMMITS}; empty when it has none.
     *
     * @param branch the branch, or null for the repository's own
     * @throws com.conxist.platform.NotFound when the connection, the repository or the branch is gone
     * @throws com.conxist.platform.Conflict as for {@link #newestPullRequest}
     */
    Optional<Item> newestCommits(UUID connectionId, String repository, String branch);

    /**
     * What an item read before gives now, for a run that continues after a restart (ADR 0056): the same pull request,
     * or the commits up to the same one; empty when it is gone.
     *
     * @throws com.conxist.platform.Conflict as for {@link #newestPullRequest}
     */
    Optional<String> text(UUID connectionId, String repository, String itemId);

    /**
     * @param id    {@code pull:<number>} or {@code commits:<sha>}, as {@link #text} takes it back
     * @param label what the run ran on, such as "Pull request #142": a number, never what the repository says
     * @param text  the item as plain text
     */
    record Item(String id, String label, String text) {
    }
}
