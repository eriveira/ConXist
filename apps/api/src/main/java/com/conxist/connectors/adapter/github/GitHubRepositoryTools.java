package com.conxist.connectors.adapter.github;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import com.conxist.connectors.application.RepositoryAnswers;
import com.conxist.connectors.application.RepositoryHost;
import com.conxist.connectors.application.RepositoryTools;

/**
 * GitHub's MCP server (ADR 0055), signed in through ConXist's own GitHub App. The repositories come from the app's
 * installations through {@link RepositoryHost}, not from the server.
 */
public final class GitHubRepositoryTools implements RepositoryTools {

    public static final String ID = "github";
    /** A fine-grained token's start: the only pasted token ConXist keeps for GitHub (ADR 0060). */
    public static final String TOKEN_PREFIX = "github_pat_";
    /**
     * The tools of GitHub's MCP server ConXist offers: reads only, as ConXist's GitHub App may only read. Opening a pull
     * request or commenting, and never merging, pushing or deleting, come with a later decision (ADR 0055).
     */
    public static final Set<String> TOOLS = Set.of("get_file_contents", "list_branches", "list_commits",
            "get_commit", "list_pull_requests", "pull_request_read", "search_code", "list_tags", "get_me");
    private static final int PAGE_SIZE = 30;

    private final RepositoryAnswers answers = new JacksonGitHubAnswers();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Set<String> offered() {
        return TOOLS;
    }

    @Override
    public Optional<List<RepositoryHost.Repository>> repositories(Caller call) {
        return Optional.empty();
    }

    @Override
    public List<String> branches(Caller call, Repo repo) {
        Map<String, Object> arguments = repo(repo);
        arguments.put("perPage", 100);
        return answers.branches(call.call("list_branches", arguments));
    }

    @Override
    public List<RepositoryAnswers.Entry> folder(Caller call, Repo repo, String ref, String path) {
        return answers.folder(call.call("get_file_contents", at(repo, ref, path)));
    }

    @Override
    public String file(Caller call, Repo repo, String ref, String path) {
        return answers.file(call.call("get_file_contents", at(repo, ref, path)));
    }

    @Override
    public List<RepositoryAnswers.PullSummary> pulls(Caller call, Repo repo, boolean open) {
        Map<String, Object> arguments = repo(repo);
        arguments.put("state", open ? "open" : "closed");
        arguments.put("perPage", PAGE_SIZE);
        return answers.pulls(call.call("list_pull_requests", arguments));
    }

    @Override
    public RepositoryAnswers.Pull pull(Caller call, Repo repo, int number) {
        return answers.pull(call.call("pull_request_read", pull(repo, number, "get")));
    }

    @Override
    public String diff(Caller call, Repo repo, int number) {
        return call.call("pull_request_read", pull(repo, number, "get_diff"));
    }

    @Override
    public List<RepositoryAnswers.Commit> commits(Caller call, Repo repo, String ref) {
        Map<String, Object> arguments = repo(repo);
        if (!ref.isEmpty()) {
            arguments.put("sha", ref);
        }
        arguments.put("perPage", PAGE_SIZE);
        return answers.commits(call.call("list_commits", arguments));
    }

    private static Map<String, Object> repo(Repo repo) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("owner", repo.owner());
        arguments.put("repo", repo.name());
        return arguments;
    }

    private static Map<String, Object> pull(Repo repo, int number, String method) {
        Map<String, Object> arguments = repo(repo);
        arguments.put("pullNumber", number);
        arguments.put("method", method);
        return arguments;
    }

    private static Map<String, Object> at(Repo repo, String ref, String path) {
        Map<String, Object> arguments = repo(repo);
        arguments.put("path", path.isEmpty() ? "/" : path);
        if (!ref.isEmpty()) {
            arguments.put("ref", "refs/heads/" + ref);
        }
        return arguments;
    }
}
