package com.conxist.agents.application;

import java.util.UUID;

/** One skill of the workspace. */
public final class ReadSkill {

    private final SkillBook book;

    public ReadSkill(SkillBook book) {
        this.book = book;
    }

    public SkillView get(UUID skillId) {
        return book.view(book.load(skillId));
    }
}
