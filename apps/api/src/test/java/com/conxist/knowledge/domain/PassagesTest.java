package com.conxist.knowledge.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PassagesTest {

    private static final KnowledgeSettings SMALL = new KnowledgeSettings("text-embedding-3-small", 200, 1, 10, 0.3, true);

    @Test
    void transcript_lines_become_turns_with_times_and_headers_are_left_out() {
        String text = """
                # Launch review
                Recorded 2026-11-16 15:04 UTC

                ## Transcript
                [00:00:00] Ana: The launch date is March 3.
                [00:00:04] Luis: Agreed.
                """;

        List<Passages.Passage> passages = Passages.of(text, Passages.header("Launch review",
                Instant.parse("2026-11-16T15:04:00Z")), SMALL);

        assertThat(passages).singleElement().satisfies(passage -> {
            assertThat(passage.from()).isEqualTo("00:00:00");
            assertThat(passage.to()).isEqualTo("00:00:04");
            assertThat(passage.text()).isEqualTo("Ana: The launch date is March 3.\nLuis: Agreed.");
            assertThat(passage.embedded()).startsWith("Launch review · 2026-11-16\n\n").endsWith(passage.text());
        });
    }

    @Test
    void long_meetings_are_cut_near_the_size_asked_and_the_last_turn_starts_the_next() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            text.append("[00:%02d:00] Speaker %d: %s\n".formatted(i, i, "word ".repeat(40)));
        }

        List<Passages.Passage> passages = Passages.of(text.toString(), "", SMALL);

        assertThat(passages).hasSizeGreaterThan(5);
        assertThat(passages).allSatisfy(passage -> assertThat(passage.text().length()).isLessThanOrEqualTo(800 + 250));
        assertThat(passages.get(1).from()).isEqualTo(passages.get(0).to());
        assertThat(passages.getLast().to()).isEqualTo("00:39:00");
        assertThat(passages).extracting(Passages.Passage::ordinal).containsExactly(
                java.util.stream.IntStream.range(0, passages.size()).boxed().toArray(Integer[]::new));
    }

    @Test
    void without_the_title_in_front_only_the_words_are_embedded_and_one_huge_line_is_split_not_cut() {
        KnowledgeSettings plain = new KnowledgeSettings("text-embedding-3-small", 200, 0, 10, 0.3, false);
        String text = "> A summary line.\n[00:00:01] Ana: " + "x".repeat(10_000);

        List<Passages.Passage> passages = Passages.of(text, "Title", plain);

        assertThat(passages).hasSize(3);
        assertThat(passages.get(0).text()).isEqualTo("A summary line.");
        assertThat(passages.get(0).from()).isEmpty();
        assertThat(passages.get(1).text()).hasSize(Passages.MAX_TURN_CHARACTERS).startsWith("Ana: ");
        assertThat(passages.get(2).text()).hasSize(10_005 - Passages.MAX_TURN_CHARACTERS);
        assertThat(passages.get(2).from()).isEqualTo("00:00:01");
        assertThat(passages.get(1).embedded()).isEqualTo(passages.get(1).text());
    }

    @Test
    void an_empty_meeting_has_no_passage() {
        assertThat(Passages.of("# Title\n\n", "Title", SMALL)).isEmpty();
    }
}
