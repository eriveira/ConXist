package com.conxist.agents.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.UUID;
import com.conxist.agents.domain.AgentStatus;
import com.conxist.agents.domain.SkillDefinition;
import com.conxist.agents.domain.SkillSource;
import com.conxist.platform.Conflict;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.testing.FixedWorkspace;
import com.conxist.testing.ImmediateUnitOfWork;
import com.conxist.testing.TestClock;
import org.junit.jupiter.api.Test;

class SkillsTest {

    private final TestClock.Moving clock = TestClock.moving();
    private FixedWorkspace workspace = FixedWorkspace.standard();
    private final SkillBook book = new SkillBook(new InMemorySkills(), () -> workspace.id(),
            new ImmediateUnitOfWork(), clock);
    private final AddSkill add = new AddSkill(book);
    private final ListSkills list = new ListSkills(book);
    private final ReadSkill read = new ReadSkill(book);
    private final SaveSkill save = new SaveSkill(book);
    private final ArchiveSkill archive = new ArchiveSkill(book);

    @Test
    void a_workspace_starts_with_no_skills() {
        assertThat(list.list()).isEmpty();
    }

    @Test
    void a_new_skill_is_not_ready_until_it_says_when_to_use_it_and_what_to_do() {
        SkillView created = add.create(" Acme style ");

        assertThat(created.definition().name()).isEqualTo("Acme style");
        assertThat(created.source()).isEqualTo(SkillSource.YOURS);
        assertThat(created.problems()).containsExactly("description-required", "instructions-required");
        assertThat(list.list()).singleElement().extracting(SkillSummary::ready).isEqualTo(false);
    }

    @Test
    void edits_are_saved_as_they_are_made() {
        SkillView written = written("Acme style", "Say customer.");
        clock.advance(Duration.ofMinutes(1));
        SkillView edited = save.save(written.id(), written.revision(), definition("Acme style", "Be short."));

        assertThat(read.get(edited.id()).definition().instructions()).isEqualTo("Be short.");
        assertThat(edited.problems()).isEmpty();
        assertThat(list.list()).singleElement().extracting(SkillSummary::ready).isEqualTo(true);
    }

    @Test
    void a_stale_editor_cannot_overwrite_a_newer_save() {
        SkillView created = written("Acme style", "Say customer.");

        assertThatThrownBy(() -> save.save(created.id(), 1, definition("Acme style", "Other.")))
                .isInstanceOf(Conflict.class);
    }

    @Test
    void names_are_unique_in_a_workspace_ignoring_case() {
        add.create("Acme style");

        assertCode(() -> add.create("ACME STYLE"), "skill.name-taken");
    }

    @Test
    void an_imported_skill_md_becomes_a_skill_to_check() {
        SkillView imported = add.importMarkdown("""
                ---
                name: release-notes
                description: "When writing release notes from merged work."
                allowed-tools: Bash
                ---
                # Release notes

                List the meetings with list_meetings, then group changes by New, Improved and Fixed.
                """);

        assertThat(imported.source()).isEqualTo(SkillSource.IMPORTED);
        assertThat(imported.definition().name()).isEqualTo("Release notes");
        assertThat(imported.definition().description()).isEqualTo("When writing release notes from merged work.");
    }

    @Test
    void archived_skills_stay_listed_and_can_come_back() {
        SkillView created = written("Acme style", "Say customer.");
        SkillView archived = archive.archive(created.id(), created.revision());

        assertThat(list.list()).filteredOn(s -> s.id().equals(created.id())).singleElement()
                .extracting(SkillSummary::status).isEqualTo(AgentStatus.ARCHIVED);
        assertCode(() -> save.save(archived.id(), archived.revision(), definition("Acme style", "Other.")),
                "skill.archived");
        assertThat(archive.unarchive(archived.id(), archived.revision()).status()).isEqualTo(AgentStatus.ACTIVE);
    }

    @Test
    void another_workspaces_skill_is_not_found() {
        SkillView created = written("Acme style", "Say customer.");
        workspace = new FixedWorkspace(UUID.randomUUID());

        assertThatThrownBy(() -> read.get(created.id())).isInstanceOf(NotFound.class);
        assertThat(list.list()).isEmpty();
    }

    /** A new skill with a description and instructions, saved once, so it is at revision 2. */
    private SkillView written(String name, String instructions) {
        SkillView created = add.create(name);
        return save.save(created.id(), created.revision(), definition(name, instructions));
    }

    private static SkillDefinition definition(String name, String instructions) {
        return new SkillDefinition(name, "When writing for customers.", instructions);
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo(code);
    }
}
