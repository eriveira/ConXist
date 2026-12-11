package com.conxist.agents.application;

import java.util.List;

/** The skills the workspace keeps, the most recently changed first. */
public final class ListSkills {

    private final SkillBook book;

    public ListSkills(SkillBook book) {
        this.book = book;
    }

    public List<SkillSummary> list() {
        return book.skills().findAll(book.workspaceId()).stream()
                .map(skill -> new SkillSummary(skill.id(), skill.definition().name(),
                        skill.definition().description(), skill.source(), skill.status(),
                        skill.definition().problems().isEmpty(), skill.updatedAt()))
                .toList();
    }
}
