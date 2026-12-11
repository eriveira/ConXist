package com.conxist.agents.application;

import java.util.UUID;
import com.conxist.agents.domain.Skill;
import com.conxist.agents.domain.SkillDefinition;
import com.conxist.agents.domain.SkillMarkdown;
import com.conxist.agents.domain.SkillSource;

/** Adds a skill to the workspace: a new one, or one imported from a SKILL.md. */
public final class AddSkill {

    private final SkillBook book;

    public AddSkill(SkillBook book) {
        this.book = book;
    }

    public SkillView create(String name) {
        return book.insert(newSkill(SkillSource.YOURS, new SkillDefinition(name, "", "")));
    }

    /** Reads a SKILL.md into a new skill for the person to check. No agent follows it until a person adds it to one. */
    public SkillView importMarkdown(String markdown) {
        return book.insert(newSkill(SkillSource.IMPORTED, SkillMarkdown.read(markdown)));
    }

    private Skill newSkill(SkillSource source, SkillDefinition definition) {
        return Skill.create(UUID.randomUUID(), book.workspaceId(), source, definition, book.clock().instant());
    }
}
