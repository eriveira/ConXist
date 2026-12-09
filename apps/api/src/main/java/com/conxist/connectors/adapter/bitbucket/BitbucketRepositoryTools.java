package com.conxist.connectors.adapter.bitbucket;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import com.conxist.connectors.application.RepositoryAnswers;
import com.conxist.connectors.application.RepositoryHost;
import com.conxist.connectors.application.RepositoryTools;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bitbucket Cloud through Atlassian's MCP server (ADR 0057), each person signed in to their own Atlassian
 * organization. Its answers are Bitbucket's REST shapes, at the top or inside {@code data}; a person's email in a
 * commit's author line is never shown, only the name.
 */
public final class BitbucketRepositoryTools implements RepositoryTools {

    public static final String ID = "bitbucket";
    /**
     * The tools of Atlassian's MCP server ConXist offers for Bitbucket: reads of workspaces, repositories, code, pull
     * requests and commits. Its Jira, Confluence and other tools, pipelines, and every tool that changes something
     * (pull requests, comments, branches, commits, merges) are never offered (ADR 0057).
     */
    public static final Set<String> TOOLS = Set.of("listBitbucketWorkspaces", "getBitbucketWorkspace",
            "listBitbucketWorkspaceProjects", "listBitbucketRepositories", "getBitbucketRepository",
            "getBitbucketRepoFileContent", "getBitbucketRepoBranch", "getBitbucketRepoCommit", "listBitbucketRepoCommits",
            "listBitbucketRepoPullRequests", "getBitbucketRepoPullRequest", "getBitbucketRepoPullRequestDiff",
            "listBitbucketRepoPullRequestComments", "listBitbucketRepoCommitPullRequests");
    /**
     * The Atlassian scopes ConXist may ask for: Bitbucket's reads and staying signed in, never a write (ADR 0057). The
     * sign-in asks for those of them Atlassian lists.
     */
    public static final Set<String> READ_SCOPES = Set.of("read:bitbucket:agent-interface", "read:repository:bitbucket",
            "read:pullrequest:bitbucket", "read:workspace:bitbucket", "read:project:bitbucket", "read:me",
            "offline_access");
    static final int MAX_WORKSPACES = 20;
    static final int MAX_PAGES = 5;
    private static final int PAGE_SIZE = 30;
    private static final int LIST_SIZE = 100;
    /** Atlassian's most pull requests on one page. */
    private static final int PULLS_PAGE = 50;
    /** At most this many calls list repositories on one look, so a slow Atlassian can't hold the view for minutes. */
    static final int MAX_LIST_CALLS = 10;

    private final JsonMapper json = JsonMapper.builder().build();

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
        List<RepositoryHost.Repository> repositories = new ArrayList<>();
        int calls = 1;
        for (String workspace : workspaces(call)) {
            for (int page = 1; page <= MAX_PAGES && calls < MAX_LIST_CALLS
                    && repositories.size() < RepositoryHost.MAX_REPOSITORIES; page++) {
                calls++;
                Map<String, Object> arguments = new LinkedHashMap<>();
                arguments.put("workspaceId", workspace);
                arguments.put("sort", "-updated_on");
                arguments.put("page", page);
                arguments.put("pagelen", LIST_SIZE);
                JsonNode answer = read(call.call("listBitbucketRepositories", arguments));
                for (JsonNode repository : values(answer)) {
                    String fullName = repository.path("full_name").asString("");
                    if (!fullName.isEmpty() && repositories.size() < RepositoryHost.MAX_REPOSITORIES) {
                        repositories.add(new RepositoryHost.Repository(fullName,
                                repository.path("is_private").asBoolean(true),
                                repository.path("mainbranch").path("name").asString(""),
                                repository.path("description").asString("")));
                    }
                }
                if (answer.path("next").asString("").isEmpty()) {
                    break;
                }
            }
        }
        return Optional.of(repositories);
    }

    private List<String> workspaces(Caller call) {
        JsonNode answer = read(call.call("listBitbucketWorkspaces", Map.of("limit", MAX_WORKSPACES)));
        List<String> slugs = new ArrayList<>();
        for (JsonNode workspace : values(answer)) {
            String slug = workspace.path("slug").asString("");
            if (!slug.isEmpty() && slugs.size() < MAX_WORKSPACES) {
                slugs.add(slug);
            }
        }
        return slugs;
    }

    /**
     * Atlassian's server lists no branches, so these are the repository's own and the ones its open pull requests come
     * from and go into.
     */
    @Override
    public List<String> branches(Caller call, Repo repo) {
        Set<String> branches = new LinkedHashSet<>();
        String main = main(call, repo);
        if (!main.isEmpty()) {
            branches.add(main);
        }
        Map<String, Object> arguments = repo(repo);
        arguments.put("state", "OPEN");
        arguments.put("pagelen", PULLS_PAGE);
        for (JsonNode pull : values(read(call.call("listBitbucketRepoPullRequests", arguments)))) {
            addBranch(branches, pull.path("source"));
            addBranch(branches, pull.path("destination"));
        }
        return List.copyOf(branches);
    }

    private static void addBranch(Set<String> branches, JsonNode side) {
        String name = side.path("branch").path("name").asString("");
        if (!name.isEmpty()) {
            branches.add(name);
        }
    }

    @Override
    public List<RepositoryAnswers.Entry> folder(Caller call, Repo repo, String ref, String path) {
        Map<String, Object> arguments = at(call, repo, ref, path);
        arguments.put("pagelen", LIST_SIZE);
        List<RepositoryAnswers.Entry> entries = new ArrayList<>();
        JsonNode answer = read(call.call("getBitbucketRepoFileContent", arguments));
        if (!answer.has("values")) {
            throw new IllegalArgumentException("not a folder");
        }
        for (JsonNode entry : values(answer)) {
            String full = entry.path("path").asString("");
            if (full.isEmpty()) {
                continue;
            }
            boolean folder = "commit_directory".equals(entry.path("type").asString(""));
            entries.add(new RepositoryAnswers.Entry(full.substring(full.lastIndexOf('/') + 1), full, folder,
                    folder ? 0 : entry.path("size").asLong(0)));
        }
        entries.sort(Comparator.comparing((RepositoryAnswers.Entry entry) -> !entry.folder())
                .thenComparing(entry -> entry.name().toLowerCase(Locale.ROOT)));
        return entries;
    }

    @Override
    public String file(Caller call, Repo repo, String ref, String path) {
        JsonNode content = read(call.call("getBitbucketRepoFileContent", at(call, repo, ref, path))).path("content");
        return content.isString() ? content.asString() : null;
    }

    @Override
    public List<RepositoryAnswers.PullSummary> pulls(Caller call, Repo repo, boolean open) {
        List<RepositoryAnswers.PullSummary> pulls = new ArrayList<>();
        for (String state : open ? List.of("OPEN") : List.of("MERGED", "DECLINED", "SUPERSEDED")) {
            Map<String, Object> arguments = repo(repo);
            arguments.put("state", state);
            arguments.put("pagelen", PAGE_SIZE);
            for (JsonNode pull : values(read(call.call("listBitbucketRepoPullRequests", arguments)))) {
                int number = pull.path("id").asInt(0);
                if (number > 0) {
                    pulls.add(new RepositoryAnswers.PullSummary(number, pull.path("title").asString(""), state(pull),
                            pull.path("author").path("display_name").asString(""),
                            pull.path("updated_on").asString("")));
                }
            }
        }
        pulls.sort(Comparator.comparingInt(RepositoryAnswers.PullSummary::number).reversed());
        return pulls.size() > PAGE_SIZE ? List.copyOf(pulls.subList(0, PAGE_SIZE)) : pulls;
    }

    @Override
    public RepositoryAnswers.Pull pull(Caller call, Repo repo, int number) {
        JsonNode pull = read(call.call("getBitbucketRepoPullRequest", pullArguments(repo, number)));
        if (pull.path("id").asInt(0) < 1) {
            throw new IllegalArgumentException("no pull request");
        }
        String body = pull.path("summary").path("raw").asString(pull.path("description").asString(""));
        return new RepositoryAnswers.Pull(pull.path("id").asInt(), pull.path("title").asString(""), state(pull),
                pull.path("author").path("display_name").asString(""),
                pull.path("destination").path("branch").path("name").asString(""),
                pull.path("source").path("branch").path("name").asString(""), body, 0, 0, 0,
                pull.path("updated_on").asString(""));
    }

    @Override
    public String diff(Caller call, Repo repo, int number) {
        String answer = call.call("getBitbucketRepoPullRequestDiff", pullArguments(repo, number));
        if (!answer.stripLeading().startsWith("{")) {
            return answer;
        }
        JsonNode diff = read(answer).path("diff");
        if (!diff.isString()) {
            throw new IllegalArgumentException("no diff");
        }
        return diff.asString();
    }

    @Override
    public List<RepositoryAnswers.Commit> commits(Caller call, Repo repo, String ref) {
        Map<String, Object> arguments = repo(repo);
        if (!ref.isEmpty()) {
            arguments.put("include", ref);
        }
        arguments.put("pagelen", PAGE_SIZE);
        List<RepositoryAnswers.Commit> commits = new ArrayList<>();
        for (JsonNode commit : values(read(call.call("listBitbucketRepoCommits", arguments)))) {
            String sha = commit.path("hash").asString("");
            if (!sha.isEmpty()) {
                commits.add(new RepositoryAnswers.Commit(sha, commit.path("message").asString(""), author(commit),
                        commit.path("date").asString("")));
            }
        }
        return commits;
    }

    /** The person's name: Bitbucket's user, else the name in the raw author line, never its email. */
    static String author(JsonNode commit) {
        String name = commit.path("author").path("user").path("display_name").asString("");
        if (!name.isEmpty()) {
            return name;
        }
        String raw = commit.path("author").path("raw").asString("");
        int email = raw.indexOf('<');
        String written = (email < 0 ? raw : raw.substring(0, email)).strip();
        return written.contains("@") ? "" : written;
    }

    private static String state(JsonNode pull) {
        return switch (pull.path("state").asString("")) {
            case "OPEN" -> "open";
            case "MERGED" -> "merged";
            case "DECLINED", "SUPERSEDED" -> "closed";
            default -> "";
        };
    }

    /** The repository's own branch, for a look that names none. */
    private String main(Caller call, Repo repo) {
        return read(call.call("getBitbucketRepository", repo(repo))).path("mainbranch").path("name").asString("");
    }

    private Map<String, Object> at(Caller call, Repo repo, String ref, String path) {
        Map<String, Object> arguments = repo(repo);
        String branch = ref.isEmpty() ? main(call, repo) : ref;
        if (branch.isEmpty()) {
            throw new IllegalArgumentException("no branch");
        }
        arguments.put("referenceOrSha", branch);
        if (!path.isEmpty()) {
            arguments.put("path", path);
        }
        return arguments;
    }

    private static Map<String, Object> repo(Repo repo) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("workspaceId", repo.owner());
        arguments.put("repoId", repo.name());
        return arguments;
    }

    private static Map<String, Object> pullArguments(Repo repo, int number) {
        Map<String, Object> arguments = repo(repo);
        arguments.put("prId", number);
        return arguments;
    }

    /** The answer's object: Bitbucket's own, or the one Atlassian's server puts in {@code data}. */
    private JsonNode read(String answer) {
        JsonNode node = json.readTree(answer);
        if (!node.isObject()) {
            throw new IllegalArgumentException("not an object");
        }
        JsonNode data = node.path("data");
        return data.isObject() ? data : node;
    }

    private static Iterable<JsonNode> values(JsonNode answer) {
        JsonNode values = answer.path("values");
        if (!values.isArray()) {
            throw new IllegalArgumentException("no list");
        }
        return values;
    }
}
