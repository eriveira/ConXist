package com.conxist.agents.application;

import java.util.UUID;
import com.conxist.agents.domain.Skill;
import com.conxist.agents.domain.SkillDefinition;

/** Saves the skill as the person edits it. Every agent that follows it follows what is saved (ADR 0066). */
public final class SaveSkill {

    private final SkillBook book;

    public SaveSkill(SkillBook book) {
        this.book = book;
    }

    public SkillView save(UUID skillId, long expectedRevision, SkillDefinition definition) {
        return book.inTransaction(() -> {
            Skill skill = book.load(skillId, expectedRevision);
            Skill changed = skill.withDefinition(definition, book.clock().instant());
            book.save(skill, changed);
            return book.view(changed);
        });
    }
}
