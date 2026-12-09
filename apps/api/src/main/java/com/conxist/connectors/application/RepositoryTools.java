package com.conxist.connectors.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * How one code host's MCP server is asked for what a repository view shows (ADR 0055, ADR 0057): which of its tools,
 * with which arguments, and how its answers read. {@link BrowseRepositories} checks every input before and makes every
 * call, so a host only shapes them. A method throws when an answer is not what the tool returns, so the view says so
 * instead of showing half of it.
 */
public interface RepositoryTools {

    /** The supported server this host is, such as {@code github}: its view's name. */
    String id();

    /** The host's tools ConXist offers a workspace: reads only; never a merge, push or delete. */
    Set<String> offered();

    /** Calls one tool of the connection and gives its text; it refuses a tool the workspace didn't allow. */
    @FunctionalInterface
    interface Caller {
        String call(String tool, Map<String, Object> arguments);
    }

    /** A repository, checked: {@code owner} is GitHub's owner or Bitbucket's workspace. */
    record Repo(String owner, String name) {
    }

    /**
     * The repositories the connection reads, at most {@link RepositoryHost#MAX_REPOSITORIES}; empty when the host
     * lists them outside its MCP server, through {@link RepositoryHost} (GitHub's app installations).
     */
    Optional<List<RepositoryHost.Repository>> repositories(Caller call);

    /** The repository's branches, the one a person sees first at the top. */
    List<String> branches(Caller call, Repo repo);

    /** A folder at a branch ({@code ref} empty for the repository's own), the top folder for an empty path. */
    List<RepositoryAnswers.Entry> folder(Caller call, Repo repo, String ref, String path);

    /** A file's text; null for a file that is not text. */
    String file(Caller call, Repo repo, String ref, String path);

    /** @param open open pull requests, else closed and merged ones */
    List<RepositoryAnswers.PullSummary> pulls(Caller call, Repo repo, boolean open);

    RepositoryAnswers.Pull pull(Caller call, Repo repo, int number);

    /** The pull request's changes as a unified diff, as the host gives it. */
    String diff(Caller call, Repo repo, int number);

    List<RepositoryAnswers.Commit> commits(Caller call, Repo repo, String ref);
}
