package com.conxist.connectors.adapter.bitbucket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.conxist.connectors.application.RepositoryTools;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class BitbucketRepositoryToolsTest {

    private final BitbucketRepositoryTools tools = new BitbucketRepositoryTools();
    private final RepositoryTools.Repo repo = new RepositoryTools.Repo("acme", "web-app");
    private final List<String> called = new ArrayList<>();

    @Test
    void repositories_page_through_each_workspace_and_stop_at_the_call_limit() {
        RepositoryTools.Caller call = (tool, arguments) -> {
            called.add(tool);
            if (tool.equals("listBitbucketWorkspaces")) {
                return "{\"values\":[{\"slug\":\"a\"},{\"slug\":\"b\"},{\"slug\":\"c\"}]}";
            }
            // Every page says there is another: only the call limit stops it.
            return "{\"data\":{\"values\":[{\"full_name\":\"" + arguments.get("workspaceId") + "/r"
                    + arguments.get("page") + "\"}],\"next\":\"more\"}}";
        };
        var repositories = tools.repositories(call).orElseThrow();
        assertThat(called).hasSize(BitbucketRepositoryTools.MAX_LIST_CALLS);
        assertThat(repositories).hasSize(BitbucketRepositoryTools.MAX_LIST_CALLS - 1);
        assertThat(repositories.getFirst().fullName()).isEqualTo("a/r1");
        assertThat(repositories.get(BitbucketRepositoryTools.MAX_PAGES).fullName()).isEqualTo("b/r1");
        assertThat(repositories.getFirst().privateRepository()).isTrue();
    }

    @Test
    void a_commit_shows_its_authors_name_and_never_an_email() {
        assertThat(author("{\"author\":{\"user\":{\"display_name\":\"Sam Lee\"},\"raw\":\"x <s@a.test>\"}}"))
                .isEqualTo("Sam Lee");
        assertThat(author("{\"author\":{\"raw\":\"Sam Lee <sam@acme.test>\"}}")).isEqualTo("Sam Lee");
        assertThat(author("{\"author\":{\"raw\":\"sam@acme.test <sam@acme.test>\"}}")).isEmpty();
        assertThat(author("{\"author\":{\"raw\":\"sam@acme.test\"}}")).isEmpty();
        assertThat(author("{\"author\":{\"raw\":\"Sam\"}}")).isEqualTo("Sam");
    }

    @Test
    void closed_pull_requests_are_merged_declined_and_superseded_ones_newest_first() {
        RepositoryTools.Caller call = (tool, arguments) -> {
            String state = (String) arguments.get("state");
            int id = switch (state) { case "MERGED" -> 3; case "DECLINED" -> 5; default -> 4; };
            return "{\"values\":[{\"id\":" + id + ",\"title\":\"T\",\"state\":\"" + state + "\"}]}";
        };
        assertThat(tools.pulls(call, repo, false)).extracting(p -> p.number() + " " + p.state())
                .containsExactly("5 closed", "4 closed", "3 merged");
    }

    @Test
    void a_diff_reads_as_raw_text_or_inside_json_and_a_file_without_text_has_none() {
        assertThat(tools.diff((tool, arguments) -> "diff --git a/x b/x\n", repo, 1)).isEqualTo("diff --git a/x b/x\n");
        assertThat(tools.diff((tool, arguments) -> "{\"diff\":\"+a\"}", repo, 1)).isEqualTo("+a");
        assertThat(tools.file((tool, arguments) -> "{\"data\":{\"size\":3}}", repo, "main", "logo.png")).isNull();
    }

    @Test
    void a_file_asked_for_as_a_folder_is_refused_and_no_branch_names_the_repositorys_own() {
        assertThatThrownBy(() -> tools.folder((tool, arguments) -> "{\"content\":\"text\"}", repo, "main", "a.md"))
                .isInstanceOf(IllegalArgumentException.class);
        List<Map<String, Object>> asked = new ArrayList<>();
        tools.folder((tool, arguments) -> {
            asked.add(arguments);
            return tool.equals("getBitbucketRepository") ? "{\"mainbranch\":{\"name\":\"trunk\"}}" : "{\"values\":[]}";
        }, repo, "", "");
        assertThat(asked.get(1)).containsEntry("referenceOrSha", "trunk").doesNotContainKey("path");
    }

    private static String author(String commit) {
        return BitbucketRepositoryTools.author(JsonMapper.builder().build().readTree(commit));
    }
}
