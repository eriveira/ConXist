package com.conxist.connectors.adapter.github;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import com.conxist.connectors.application.RepositoryAnswers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * GitHub's MCP server's answers (ADR 0053): JSON as GitHub's REST API gives it, in full or in the server's shorter
 * shapes, so each field is read where either puts it. A file comes as a line about the download, then its text.
 */
public final class JacksonGitHubAnswers implements RepositoryAnswers {

    private static final Pattern DOWNLOAD_LINE = Pattern.compile("^successfully downloaded [^\\n]*\\n?");
    private final JsonMapper json = JsonMapper.builder().build();

    @Override
    public List<String> branches(String answer) {
        List<String> branches = new ArrayList<>();
        for (JsonNode branch : array(answer)) {
            String name = branch.path("name").asString("");
            if (!name.isEmpty()) {
                branches.add(name);
            }
        }
        return branches;
    }

    @Override
    public List<Entry> folder(String answer) {
        List<Entry> entries = new ArrayList<>();
        for (JsonNode entry : array(answer)) {
            String name = entry.path("name").asString("");
            String path = entry.path("path").asString(name);
            if (!name.isEmpty()) {
                boolean folder = "dir".equals(entry.path("type").asString(""));
                entries.add(new Entry(name, path, folder, folder ? 0 : entry.path("size").asLong(0)));
            }
        }
        entries.sort(Comparator.comparing((Entry entry) -> !entry.folder())
                .thenComparing(entry -> entry.name().toLowerCase(java.util.Locale.ROOT)));
        return entries;
    }

    @Override
    public String file(String answer) {
        String first = answer.lines().findFirst().orElse("");
        if (first.startsWith("successfully downloaded") && first.contains("binary")) {
            return null;
        }
        return DOWNLOAD_LINE.matcher(answer).replaceFirst("");
    }

    @Override
    public List<PullSummary> pulls(String answer) {
        List<PullSummary> pulls = new ArrayList<>();
        for (JsonNode pull : array(answer)) {
            int number = pull.path("number").asInt(0);
            if (number > 0) {
                pulls.add(new PullSummary(number, pull.path("title").asString(""), state(pull), login(pull),
                        pull.path("updated_at").asString("")));
            }
        }
        return pulls;
    }

    @Override
    public Pull pull(String answer) {
        JsonNode pull = json.readTree(answer);
        int number = pull.path("number").asInt(0);
        if (number < 1) {
            throw new IllegalArgumentException("no pull request");
        }
        return new Pull(number, pull.path("title").asString(""), state(pull), login(pull),
                ref(pull.path("base")), ref(pull.path("head")), pull.path("body").asString(""),
                pull.path("additions").asInt(0), pull.path("deletions").asInt(0),
                pull.path("changed_files").asInt(0), pull.path("updated_at").asString(""));
    }

    @Override
    public List<Commit> commits(String answer) {
        List<Commit> commits = new ArrayList<>();
        for (JsonNode commit : array(answer)) {
            String sha = commit.path("sha").asString("");
            if (sha.isEmpty()) {
                continue;
            }
            JsonNode inner = commit.path("commit");
            String author = commit.path("author").path("login").asString("");
            if (author.isEmpty()) {
                author = inner.path("author").path("name").asString("");
            }
            commits.add(new Commit(sha, inner.path("message").asString(commit.path("message").asString("")), author,
                    inner.path("author").path("date").asString("")));
        }
        return commits;
    }

    /** The answer's list: the whole answer, or the first list inside it. */
    private JsonNode array(String answer) {
        JsonNode node = json.readTree(answer);
        if (node.isArray()) {
            return node;
        }
        for (JsonNode value : node) {
            if (value.isArray()) {
                return value;
            }
        }
        throw new IllegalArgumentException("no list");
    }

    private static String state(JsonNode pull) {
        if (pull.path("merged").asBoolean(false) || !pull.path("merged_at").asString("").isEmpty()) {
            return "merged";
        }
        return pull.path("state").asString("");
    }

    private static String login(JsonNode pull) {
        String login = pull.path("user").path("login").asString("");
        return login.isEmpty() ? pull.path("author").path("login").asString(pull.path("author").asString("")) : login;
    }

    private static String ref(JsonNode side) {
        return side.isString() ? side.asString() : side.path("ref").asString("");
    }
}
