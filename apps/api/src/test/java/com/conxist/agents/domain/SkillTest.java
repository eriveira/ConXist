package com.conxist.agents.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import com.conxist.platform.RuleViolation;
import org.junit.jupiter.api.Test;

class SkillTest {

    private static final Instant NOW = Instant.parse("2026-11-21T10:00:00Z");

    @Test
    void the_definition_trims_counts_characters_and_keeps_the_skill_md_limits() {
        SkillDefinition definition = new SkillDefinition(" Style 🤖 ", " When writing. ", "Do it.  \n");

        assertThat(definition.name()).isEqualTo("Style 🤖");
        assertThat(definition.description()).isEqualTo("When writing.");
        assertThat(definition.instructions()).isEqualTo("Do it.");
        assertThat(new SkillDefinition("🤖".repeat(64), "x".repeat(1_024), "").name()).isEqualTo("🤖".repeat(64));
        assertCode(() -> new SkillDefinition(" ", "", ""), "skill.name-required");
        assertCode(() -> new SkillDefinition("x".repeat(65), "", ""), "skill.name-too-long");
        assertCode(() -> new SkillDefinition("A", "x".repeat(1_025), ""), "skill.description-too-long");
        assertCode(() -> new SkillDefinition("A", "", "x".repeat(20_001)), "skill.instructions-too-long");
    }

    @Test
    void publishing_makes_the_next_version_and_restoring_copies_one_into_the_draft() {
        Skill skill = Skill.create(UUID.randomUUID(), UUID.randomUUID(), SkillSource.YOURS,
                new SkillDefinition("Style", "When writing.", "Be short."), NOW);
        Skill.Published v1 = skill.publish(" first ", NOW);
        Skill edited = v1.skill().withDraft(new SkillDefinition("Style", "When writing.", "Be shorter."), NOW);

        assertThat(v1.version().number()).isEqualTo(1);
        assertThat(v1.version().note()).isEqualTo("first");
        assertThat(v1.skill().draftPublished()).isTrue();
        assertThat(v1.skill().withDraft(v1.skill().draft(), NOW)).isSameAs(v1.skill());
        assertCode(() -> v1.skill().publish("", NOW), "skill.nothing-to-publish");
        assertThat(edited.restore(v1.version(), NOW).draftPublished()).isTrue();
        assertThat(edited.archive(NOW).status()).isEqualTo(AgentStatus.ARCHIVED);
    }

    @Test
    void a_skill_md_is_read_from_its_front_matter_and_body() {
        SkillDefinition skill = SkillMarkdown.read("﻿---\r\nname: 'Weekly digest'\r\ndescription: When "
                + "summing up a week.\r\nmetadata:\r\n  name: ignored\r\n---\r\n\r\nUse get_transcript.\r\n");

        assertThat(skill.name()).isEqualTo("Weekly digest");
        assertThat(skill.description()).isEqualTo("When summing up a week.");
        assertThat(skill.instructions()).isEqualTo("Use get_transcript.");
    }

    @Test
    void a_skill_md_without_front_matter_is_named_by_its_heading() {
        SkillDefinition skill = SkillMarkdown.read("# Code review\n\nCheck the tests.");

        assertThat(skill.name()).isEqualTo("Code review");
        assertThat(skill.description()).isEmpty();
        assertThat(skill.instructions()).isEqualTo("# Code review\n\nCheck the tests.");
    }

    @Test
    void a_skill_md_with_empty_front_matter_or_a_longer_rule_is_still_read() {
        assertThat(SkillMarkdown.read("---\n---\n# Name\nDo it.").name()).isEqualTo("Name");
        assertCode(() -> SkillMarkdown.read("---\nname: x\n----\n"), "skill.import-unreadable");
        assertThat(SkillMarkdown.read("---\nname: x\n---\n").instructions()).isEmpty();
    }

    @Test
    void a_quoted_description_is_read_back_as_it_was_exported() {
        String exported = "---\nname: style\ndescription: \"Say \\\"done\\\" in C:\\\\work\"\n---\nBody";
        assertThat(SkillMarkdown.read(exported).description()).isEqualTo("Say \"done\" in C:\\work");
        assertThat(SkillMarkdown.read("---\nname: x\ndescription: 'It''s short'\n---\nBody").description())
                .isEqualTo("It's short");
    }

    @Test
    void a_file_over_64_kb_is_refused_counting_bytes_not_letters() {
        assertCode(() -> SkillMarkdown.read("# N\n" + "é".repeat(SkillMarkdown.MAX_LENGTH / 2)),
                "skill.import-too-large");
    }

    @Test
    void characters_that_do_not_show_on_screen_are_removed() {
        String hidden = "Be\u200B short.\u202E" + new String(Character.toChars(0xE0041)) + "\uFEFF";
        SkillDefinition skill = new SkillDefinition("Meeting\u200B summary", "When\u2066 writing.", hidden);

        assertThat(skill.name()).isEqualTo("Meeting summary");
        assertThat(skill.description()).isEqualTo("When writing.");
        assertThat(skill.instructions()).isEqualTo("Be short.");
        assertThat(new SkillDefinition("Team 👩‍💻", "", "").name()).isEqualTo("Team 👩‍💻");
    }

    @Test
    void a_skill_md_that_cannot_be_read_is_refused_with_a_reason() {
        assertCode(() -> SkillMarkdown.read("---\nname: x\n"), "skill.import-unreadable");
        assertCode(() -> SkillMarkdown.read("No name here."), "skill.import-unreadable");
        assertCode(() -> SkillMarkdown.read("x".repeat(SkillMarkdown.MAX_LENGTH + 1)), "skill.import-too-large");
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo(code);
    }
}
