package com.conxist.connectors.adapter.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class JacksonGitHubAnswersTest {

    private final JacksonGitHubAnswers answers = new JacksonGitHubAnswers();

    @Test
    void a_folder_lists_folders_first_then_files_by_name() {
        var entries = answers.folder("""
                [{"name":"b.ts","path":"src/b.ts","type":"file","size":12},
                 {"name":"lib","path":"src/lib","type":"dir","size":0},
                 {"name":"A.md","path":"src/A.md","type":"file","size":3}]""");
        assertThat(entries).extracting(e -> e.name()).containsExactly("lib", "A.md", "b.ts");
        assertThat(entries.getFirst().folder()).isTrue();
        assertThat(entries.get(2).size()).isEqualTo(12);
    }

    @Test
    void a_file_loses_the_download_line_and_a_binary_file_has_no_text() {
        assertThat(answers.file("successfully downloaded text file (SHA: 0a1b)\n# Title\n")).isEqualTo("# Title\n");
        assertThat(answers.file("successfully downloaded binary file (SHA: 9f)")).isNull();
    }

    @Test
    void pull_requests_read_the_full_or_the_short_shape() {
        var pulls = answers.pulls("""
                [{"number":4,"title":"Full","state":"open","user":{"login":"sam"},"updated_at":"2026-12-01T00:00:00Z"},
                 {"number":5,"title":"Short","state":"closed","author":"lee","merged_at":"2026-12-02T00:00:00Z"}]""");
        assertThat(pulls).extracting(p -> p.author()).containsExactly("sam", "lee");
        assertThat(pulls.get(1).state()).isEqualTo("merged");

        var pull = answers.pull("""
                {"number":7,"title":"T","state":"open","user":{"login":"ana"},"base":{"ref":"main"},
                 "head":{"ref":"feat/x"},"body":"Why","additions":3,"deletions":1,"changed_files":2}""");
        assertThat(pull.into()).isEqualTo("main");
        assertThat(pull.from()).isEqualTo("feat/x");
        assertThat(pull.changedFiles()).isEqualTo(2);
    }

    @Test
    void commits_name_the_login_else_the_author_and_a_list_inside_an_object_is_found() {
        var commits = answers.commits("""
                {"items":[{"sha":"abc","commit":{"message":"Fix","author":{"name":"Sam","date":"2026-12-01"}}}]}""");
        assertThat(commits.getFirst().author()).isEqualTo("Sam");
        assertThat(answers.branches("[{\"name\":\"main\"},{\"name\":\"dev\"}]")).containsExactly("main", "dev");
    }

    @Test
    void an_answer_that_is_not_a_list_is_refused() {
        assertThatThrownBy(() -> answers.pulls("{\"message\":\"Not Found\"}")).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> answers.pull("[]")).isInstanceOf(RuntimeException.class);
    }
}
