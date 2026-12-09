package com.conxist.connectors.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DiffCountTest {

    private static final RepositoryAnswers.Pull UNSIZED =
            new RepositoryAnswers.Pull(1, "T", "open", "", "main", "x", "", 0, 0, 0, "");

    @Test
    void a_pull_request_without_a_size_takes_its_diffs() {
        String diff = "diff --git a/a b/a\n--- a/a\n+++ b/a\n@@ -1 +1,2 @@\n-old\n+new\n+more\n"
                + "diff --git a/b b/b\n--- a/b\n+++ b/b\n@@ -1 +0,0 @@\n-gone\n";
        RepositoryAnswers.Pull counted = DiffCount.fill(UNSIZED, diff);
        assertThat(counted.additions()).isEqualTo(2);
        assertThat(counted.deletions()).isEqualTo(2);
        assertThat(counted.changedFiles()).isEqualTo(2);
    }

    @Test
    void a_size_the_host_gave_or_an_empty_diff_is_kept() {
        RepositoryAnswers.Pull sized = new RepositoryAnswers.Pull(1, "T", "open", "", "main", "x", "", 5, 1, 1, "");
        assertThat(DiffCount.fill(sized, "+a\n")).isSameAs(sized);
        assertThat(DiffCount.fill(UNSIZED, " ")).isSameAs(UNSIZED);
    }
}
