package com.conxist.connectors.application;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import com.conxist.connectors.LiveRepositories;
import com.conxist.connectors.McpToolbox;
import com.conxist.connectors.domain.ConnectionRole;
import com.conxist.connectors.domain.McpServer;
import com.conxist.connectors.domain.SupportedServer;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A repository connection's view in Sources (ADR 0055; Bitbucket, ADR 0057): a person looks through the code, pull requests and commits of
 * the repositories the connection was given. Each look calls the server's read tools the workspace allowed, through
 * the same toolbox runs use; nothing is kept, and nothing a repository holds is ever followed as an instruction.
 */
public final class BrowseRepositories implements LiveRepositories {

    /** The longest {@code owner/name}, branch and path a view takes. */
    public static final int MAX_REPOSITORY = 201;
    public static final int MAX_REF = 255;
    public static final int MAX_PATH = 1_000;
    private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}");
    private static final Pattern REF = Pattern.compile("[A-Za-z0-9._/-]{1,255}");
    private static final String PULL = "pull:";
    private static final String COMMITS = "commits:";
    private static final Logger log = LoggerFactory.getLogger(BrowseRepositories.class);

    private final McpServerRepository servers;
    private final McpCatalogue catalogue;
    private final CallMcpTools toolbox;
    private final McpCredentials credentials;
    private final RepositoryHost host;
    private final Map<String, RepositoryTools> hosts;
    private final Map<String, ChooseAt> chooseAddresses;
    private final CurrentWorkspace workspace;
    private final Clock clock;

    /**
     * @param hosts           each code host's tools, by its supported server's id
     * @param chooseAddresses by the same id, where the person picks on the host which repositories ConXist may read;
     *                        none for a host whose sign-in reads every repository the person may
     */
    public BrowseRepositories(McpServerRepository servers, McpCatalogue catalogue, CallMcpTools toolbox,
            McpCredentials credentials, RepositoryHost host, List<RepositoryTools> hosts,
            Map<String, ChooseAt> chooseAddresses, CurrentWorkspace workspace, Clock clock) {
        this.servers = servers;
        this.catalogue = catalogue;
        this.toolbox = toolbox;
        this.credentials = credentials;
        this.host = host;
        this.hosts = hosts.stream().collect(Collectors.toUnmodifiableMap(RepositoryTools::id,
                tools -> tools));
        this.chooseAddresses = Map.copyOf(chooseAddresses);
        this.workspace = workspace;
        this.clock = clock;
    }

    /**
     * Where a person changes, on the host, which repositories ConXist may read: one place for a connection that signed
     * in through ConXist's own app, another for a pasted token (ADR 0060). Empty where there is none.
     */
    public record ChooseAt(String signedIn, String token) {

        String forAccess(RepositoryHost.Access access) {
            return access == RepositoryHost.Access.TOKEN ? token : signedIn;
        }
    }

    /** @param chooseAddress where to change, on the host, which repositories ConXist may read; empty when nowhere */
    public record Repositories(List<RepositoryHost.Repository> repositories, String chooseAddress) {
    }

    /** The repositories the connection's sign-in reads. */
    public Repositories repositories(UUID serverId) {
        Source source = source(serverId);
        McpServer server = source.server();
        ChooseAt at = chooseAddresses.get(source.tools().id());
        String choose = at == null ? "" : at.forAccess(RepositoryHost.Access.of(server.auth()));
        Optional<List<RepositoryHost.Repository>> listed =
                read(() -> source.tools().repositories(caller(source)));
        return new Repositories(listed.orElseGet(() -> fromHost(server)), choose);
    }

    /**
     * GitHub's, read with the connection's own token: the repositories its owner gave ConXist's app, or those a pasted
     * token was given (ADR 0060).
     */
    private List<RepositoryHost.Repository> fromHost(McpServer server) {
        RepositoryHost.Access access = RepositoryHost.Access.of(server.auth());
        String used = credentials.bearer(server);
        try {
            try {
                return host.repositories(used, access);
            } catch (McpGateway.SignInRefused refused) {
                return host.repositories(credentials.refreshed(server, used), access);
            }
        } catch (McpGateway.SignInRefused refused) {
            servers.markStatus(server.workspaceId(), server.id(), McpServer.Status.SIGN_IN_NEEDED, clock.instant());
            throw signInNeeded(server);
        } catch (McpGateway.Unreachable | McpGateway.AddressRefused unreachable) {
            log.info("Workspace {}: the repositories of MCP server {} could not be listed", server.workspaceId(),
                    server.id());
            throw new Conflict("repo.unreachable", server.name() + " didn't answer. Try again in a moment.");
        }
    }

    public List<String> branches(UUID serverId, String repository) {
        Source source = source(serverId);
        RepositoryTools.Repo repo = repo(repository);
        return read(() -> source.tools().branches(caller(source), repo));
    }

    /** A folder of a branch; the top folder for an empty path. */
    public List<RepositoryAnswers.Entry> folder(UUID serverId, String repository, String ref, String path) {
        Source source = source(serverId);
        RepositoryTools.Repo repo = repo(repository);
        String branch = ref(ref);
        String folder = folderPath(path);
        return read(() -> source.tools().folder(caller(source), repo, branch, folder));
    }

    public String file(UUID serverId, String repository, String ref, String path) {
        String file = folderPath(path);
        if (file.isEmpty() || file.endsWith("/")) {
            throw new NotFound("repo.file-not-found", "This file is not in the repository.");
        }
        Source source = source(serverId);
        RepositoryTools.Repo repo = repo(repository);
        String branch = ref(ref);
        return read(() -> source.tools().file(caller(source), repo, branch, file));
    }

    /** @param open open pull requests, else closed and merged ones */
    public List<RepositoryAnswers.PullSummary> pulls(UUID serverId, String repository, boolean open) {
        Source source = source(serverId);
        RepositoryTools.Repo repo = repo(repository);
        return read(() -> source.tools().pulls(caller(source), repo, open));
    }

    /** @param diff the changes as a unified diff, as the host gives it */
    public record PullView(RepositoryAnswers.Pull pull, String diff) {
    }

    public PullView pull(UUID serverId, String repository, int number) {
        if (number < 1) {
            throw new NotFound("repo.pull-not-found", "This pull request is not in the repository.");
        }
        Source source = source(serverId);
        RepositoryTools.Repo repo = repo(repository);
        RepositoryAnswers.Pull pull = read(() -> source.tools().pull(caller(source), repo, number));
        String diff = read(() -> source.tools().diff(caller(source), repo, number));
        return new PullView(DiffCount.fill(pull, diff), diff);
    }

    public List<RepositoryAnswers.Commit> commits(UUID serverId, String repository, String ref) {
        Source source = source(serverId);
        RepositoryTools.Repo repo = repo(repository);
        String branch = ref(ref);
        return read(() -> source.tools().commits(caller(source), repo, branch));
    }

    @Override
    public Set<UUID> connections(UUID workspaceId) {
        return servers.findAll(workspaceId).stream()
                .filter(server -> tools(server) != null && catalogue.plays(server, ConnectionRole.REPOSITORY))
                .map(McpServer::id).collect(Collectors.toUnmodifiableSet());
    }

    /** The newest open pull request, by number (ADR 0068), with its diff. */
    @Override
    public Optional<Item> newestPullRequest(UUID serverId, String repository) {
        return pulls(serverId, repository, true).stream()
                .max(Comparator.comparingInt(RepositoryAnswers.PullSummary::number))
                .map(newest -> pullItem(serverId, repository, newest.number()));
    }

    @Override
    public Optional<Item> newestCommits(UUID serverId, String repository, String branch) {
        List<RepositoryAnswers.Commit> commits = commits(serverId, repository, branch);
        if (commits.isEmpty()) {
            return Optional.empty();
        }
        List<RepositoryAnswers.Commit> read = commits.subList(0, Math.min(commits.size(), MAX_COMMITS));
        String newest = read.getFirst().sha();
        String label = branch == null || branch.isBlank()
                ? "Commits up to " + RepositoryText.shortSha(newest)
                : "Commits on " + branch + " up to " + RepositoryText.shortSha(newest);
        return Optional.of(new Item(COMMITS + newest, label, RepositoryText.commits(repository, read)));
    }

    @Override
    public Optional<String> text(UUID serverId, String repository, String itemId) {
        try {
            if (itemId != null && itemId.startsWith(PULL)) {
                int number = Integer.parseInt(itemId.substring(PULL.length()));
                return Optional.of(pullItem(serverId, repository, number).text());
            }
            if (itemId != null && itemId.startsWith(COMMITS)) {
                List<RepositoryAnswers.Commit> commits = commits(serverId, repository, itemId.substring(COMMITS.length()));
                return commits.isEmpty() ? Optional.empty() : Optional.of(RepositoryText.commits(repository,
                        commits.subList(0, Math.min(commits.size(), MAX_COMMITS))));
            }
        } catch (NumberFormatException | NotFound gone) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private Item pullItem(UUID serverId, String repository, int number) {
        PullView view = pull(serverId, repository, number);
        return new Item(PULL + number, "Pull request #" + number, RepositoryText.pull(repository, view.pull(), view.diff()));
    }

    private static RepositoryTools.Repo repo(String repository) {
        if (repository == null || !REPOSITORY.matcher(repository).matches() || repository.contains("..")) {
            throw new NotFound("repo.not-found", "This repository is not one this connection reads.");
        }
        int slash = repository.indexOf('/');
        return new RepositoryTools.Repo(repository.substring(0, slash), repository.substring(slash + 1));
    }

    /** A branch name, or empty for the repository's own. */
    private static String ref(String ref) {
        if (ref == null || ref.isEmpty()) {
            return "";
        }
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

    /** An answer ConXist can't read is said plainly, never shown half-read; a refusal of a call passes as it is. */
    private static <T> T read(Supplier<T> reading) {
        try {
            return reading.get();
        } catch (Conflict | NotFound said) {
            throw said;
        } catch (RuntimeException unreadable) {
            log.info("A repository answer could not be read: {}", unreadable.getClass().getSimpleName());
            throw new Conflict("repo.unreadable", "The repository answered in a way ConXist can't read. Try again later.");
        }
    }

    private record Source(McpServer server, RepositoryTools tools) {
    }

    private Source source(UUID serverId) {
        McpServer server = servers.find(workspace.id(), serverId).orElse(null);
        RepositoryTools tools = server == null ? null : tools(server);
        if (tools == null) {
            throw new NotFound("repo.connection-not-found", "This repository connection is no longer in this workspace.");
        }
        if (!catalogue.plays(server, ConnectionRole.REPOSITORY)) {
            throw new Conflict("repo.not-a-repository", server.name()
                    + " isn't a repository. Give it the Repository role in Settings › Connections to see it here.");
        }
        if (server.status() == McpServer.Status.SIGN_IN_NEEDED) {
            throw signInNeeded(server);
        }
        return new Source(server, tools);
    }

    /** Its own code host's tools, or those of the one it reads through (ADR 0065); null for a server of neither. */
    private RepositoryTools tools(McpServer server) {
        return catalogue.at(server.address())
                .filter(supported -> supported.group() == SupportedServer.Group.REPOSITORIES)
                .or(() -> catalogue.through(server.address()))
                .map(supported -> hosts.get(supported.id())).orElse(null);
    }

    private RepositoryTools.Caller caller(Source source) {
        return (tool, arguments) -> call(source.server(), tool, arguments);
    }

    private String call(McpServer server, String tool, Map<String, Object> arguments) {
        if (!server.allows(tool)) {
            throw new Conflict("repo.tool-not-allowed", "Allow " + tool + " for " + server.name()
                    + " in Settings › Connections to see this.");
        }
        McpToolbox.Result result = toolbox.callForView(ConnectionRole.REPOSITORY, new McpToolbox.ToolRef(server.id(), tool),
                arguments);
        if (result.error()) {
            // Only ids: an error may quote what the repository holds.
            log.info("Workspace {}: repository view call {} on MCP server {} failed", server.workspaceId(), tool,
                    server.id());
            boolean refused = servers.find(workspace.id(), server.id())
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
