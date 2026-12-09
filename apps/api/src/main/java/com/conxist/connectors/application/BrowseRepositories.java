package com.conxist.connectors.application;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import com.conxist.connectors.McpToolbox;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A repository connection's view in Sources (ADR 0053): a person looks through the code, pull requests and commits of
 * the repositories the connection was given. Each look calls the server's read tools the workspace allowed, through
 * the same toolbox runs use; nothing is kept, and nothing a repository holds is ever followed as an instruction.
 */
public final class BrowseRepositories {

    public static final String GITHUB = "github";
    /**
     * The tools of GitHub's MCP server ConXist offers: reads only, as ConXist's GitHub App may only read. Opening a pull
     * request or commenting, and never merging, pushing or deleting, come with a later decision (ADR 0053).
     */
    public static final Set<String> GITHUB_TOOLS = Set.of("get_file_contents", "list_branches", "list_commits",
            "get_commit", "list_pull_requests", "pull_request_read", "search_code", "list_tags", "get_me");
    /** The longest {@code owner/name}, branch and path a view takes. */
    public static final int MAX_REPOSITORY = 201;
    public static final int MAX_REF = 255;
    public static final int MAX_PATH = 1_000;
    static final int PAGE_SIZE = 30;
    private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}");
    private static final Pattern REF = Pattern.compile("[A-Za-z0-9._/-]{1,255}");
    private static final Logger log = LoggerFactory.getLogger(BrowseRepositories.class);

    private final McpServerRepository servers;
    private final McpCatalogue catalogue;
    private final CallMcpTools toolbox;
    private final McpCredentials credentials;
    private final RepositoryHost host;
    private final RepositoryAnswers answers;
    private final CurrentWorkspace workspace;
    private final String chooseAddress;
    private final Clock clock;

    /** @param chooseAddress where the person picks on GitHub which repositories ConXist's app may read */
    public BrowseRepositories(McpServerRepository servers, McpCatalogue catalogue, CallMcpTools toolbox,
            McpCredentials credentials, RepositoryHost host, RepositoryAnswers answers, CurrentWorkspace workspace,
            String chooseAddress, Clock clock) {
        this.servers = servers;
        this.catalogue = catalogue;
        this.toolbox = toolbox;
        this.credentials = credentials;
        this.host = host;
        this.answers = answers;
        this.workspace = workspace;
        this.chooseAddress = chooseAddress;
        this.clock = clock;
    }

    /** @param chooseAddress where to change, on the host, which repositories ConXist may read */
    public record Repositories(List<RepositoryHost.Repository> repositories, String chooseAddress) {
    }

    /** The repositories the connection's sign-in was given. */
    public Repositories repositories(UUID serverId) {
        McpServer server = source(serverId);
        String used = credentials.bearer(server);
        try {
            try {
                return new Repositories(host.repositories(used), chooseAddress);
            } catch (McpGateway.SignInRefused refused) {
                return new Repositories(host.repositories(credentials.refreshed(server, used)), chooseAddress);
            }
        } catch (McpGateway.SignInRefused refused) {
            servers.markStatus(server.workspaceId(), server.id(), McpServer.Status.SIGN_IN_NEEDED, clock.instant());
            throw signInNeeded(server);
        } catch (McpGateway.Unreachable | McpGateway.AddressRefused unreachable) {
            log.info("Workspace {}: the repositories of MCP server {} could not be listed", server.workspaceId(),
                    serverId);
            throw new Conflict("repo.unreachable", server.name() + " didn't answer. Try again in a moment.");
        }
    }

    public List<String> branches(UUID serverId, String repository) {
        Map<String, Object> arguments = repo(repository);
        arguments.put("perPage", 100);
        String answer = call(serverId, "list_branches", arguments);
        return read(() -> answers.branches(answer));
    }

    /** A folder of a branch; the top folder for an empty path. */
    public List<RepositoryAnswers.Entry> folder(UUID serverId, String repository, String ref, String path) {
        String answer = call(serverId, "get_file_contents", at(repository, ref, folderPath(path)));
        return read(() -> answers.folder(answer));
    }

    public String file(UUID serverId, String repository, String ref, String path) {
        String file = folderPath(path);
        if (file.isEmpty() || file.endsWith("/")) {
            throw new NotFound("repo.file-not-found", "This file is not in the repository.");
        }
        String answer = call(serverId, "get_file_contents", at(repository, ref, file));
        return read(() -> answers.file(answer));
    }

    /** @param open open pull requests, else closed and merged ones */
    public List<RepositoryAnswers.PullSummary> pulls(UUID serverId, String repository, boolean open) {
        Map<String, Object> arguments = repo(repository);
        arguments.put("state", open ? "open" : "closed");
        arguments.put("perPage", PAGE_SIZE);
        String answer = call(serverId, "list_pull_requests", arguments);
        return read(() -> answers.pulls(answer));
    }

    /** @param diff the changes as a unified diff, as the host gives it */
    public record PullView(RepositoryAnswers.Pull pull, String diff) {
    }

    public PullView pull(UUID serverId, String repository, int number) {
        if (number < 1) {
            throw new NotFound("repo.pull-not-found", "This pull request is not in the repository.");
        }
        Map<String, Object> arguments = repo(repository);
        arguments.put("pullNumber", number);
        arguments.put("method", "get");
        String answer = call(serverId, "pull_request_read", arguments);
        RepositoryAnswers.Pull pull = read(() -> answers.pull(answer));
        arguments.put("method", "get_diff");
        return new PullView(pull, call(serverId, "pull_request_read", arguments));
    }

    public List<RepositoryAnswers.Commit> commits(UUID serverId, String repository, String ref) {
        Map<String, Object> arguments = repo(repository);
        if (ref != null && !ref.isEmpty()) {
            arguments.put("sha", ref(ref));
        }
        arguments.put("perPage", PAGE_SIZE);
        String answer = call(serverId, "list_commits", arguments);
        return read(() -> answers.commits(answer));
    }

    private static Map<String, Object> repo(String repository) {
        if (repository == null || !REPOSITORY.matcher(repository).matches() || repository.contains("..")) {
            throw new NotFound("repo.not-found", "This repository is not one this connection reads.");
        }
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("owner", repository.substring(0, repository.indexOf('/')));
        arguments.put("repo", repository.substring(repository.indexOf('/') + 1));
        return arguments;
    }

    private static Map<String, Object> at(String repository, String ref, String path) {
        Map<String, Object> arguments = repo(repository);
        arguments.put("path", path.isEmpty() ? "/" : path);
        if (ref != null && !ref.isEmpty()) {
            arguments.put("ref", "refs/heads/" + ref(ref));
        }
        return arguments;
    }

    private static String ref(String ref) {
        if (!REF.matcher(ref).matches() || ref.contains("..") || ref.startsWith("/") || ref.endsWith("/")) {
            throw new NotFound("repo.branch-not-found", "This branch is not in the repository.");
        }
        return ref;
    }

    /** A path inside the repository: no way out of it, no leading slash. */
    private static String folderPath(String path) {
        String value = path == null ? "" : path.strip();
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        boolean outside = value.length() > MAX_PATH || value.chars().anyMatch(c -> c < ' ' || c == 127 || c == '\\')
                || List.of(value.split("/")).contains("..");
        if (outside) {
            throw new NotFound("repo.file-not-found", "This file is not in the repository.");
        }
        return value;
    }

    /** An answer ConXist can't read is said plainly, never shown half-read. */
    private static <T> T read(Supplier<T> reading) {
        try {
            return reading.get();
        } catch (RuntimeException unreadable) {
            log.info("A repository answer could not be read: {}", unreadable.getClass().getSimpleName());
            throw new Conflict("repo.unreadable", "The repository answered in a way ConXist can't read. Try again later.");
        }
    }

    private McpServer source(UUID serverId) {
        McpServer server = servers.find(workspace.id(), serverId)
                .filter(found -> catalogue.at(found.address()).filter(s -> GITHUB.equals(s.id())).isPresent())
                .orElseThrow(() -> new NotFound("repo.connection-not-found",
                        "This repository connection is no longer in this workspace."));
        if (!catalogue.plays(server, ConnectionRole.SOURCE)) {
            throw new Conflict("repo.not-a-source", server.name()
                    + " isn't a source. Give it the Source role in Settings › Connections to see it here.");
        }
        if (server.status() == McpServer.Status.SIGN_IN_NEEDED) {
            throw signInNeeded(server);
        }
        return server;
    }

    private String call(UUID serverId, String tool, Map<String, Object> arguments) {
        McpServer server = source(serverId);
        if (!server.allows(tool)) {
            throw new Conflict("repo.tool-not-allowed", "Allow " + tool + " for " + server.name()
                    + " in Settings › Connections to see this.");
        }
        McpToolbox.Result result = toolbox.callForView(new McpToolbox.ToolRef(serverId, tool), arguments);
        if (result.error()) {
            // Only ids: an error may quote what the repository holds.
            log.info("Workspace {}: repository view call {} on MCP server {} failed", server.workspaceId(), tool,
                    serverId);
            boolean refused = servers.find(workspace.id(), serverId)
                    .map(after -> after.status() == McpServer.Status.SIGN_IN_NEEDED).orElse(false);
            throw refused ? signInNeeded(server) : new Conflict("repo.unreachable",
                    server.name() + " couldn't show this. It may have moved, or the repository isn't one ConXist"
                            + " was given.");
        }
        return result.text();
    }

    private static Conflict signInNeeded(McpServer server) {
        return new Conflict("repo.sign-in-needed",
                server.name() + " needs you to sign in again in Settings › Connections.");
    }
}
