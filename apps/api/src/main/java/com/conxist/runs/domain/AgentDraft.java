package com.conxist.runs.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * An agent Tuga drafted (ADR 0029), as the person sees it before creating it. Nothing of it is kept: creating it is the
 * person's own step. The limits are the agent's (ADR 0010), so a draft can always be saved as it is.
 *
 * @param skills        skills of the workspace that fit, each at the version Tuga saw
 * @param missingSkills ways of working the agent needs that no skill of the workspace covers
 */
public record AgentDraft(String purpose, String instructions, List<PickedSkill> skills,
        List<MissingSkill> missingSkills) {

    public static final int MAX_PURPOSE = 200;
    public static final int MAX_INSTRUCTIONS = 8_000;
    public static final int MAX_SKILLS = 10;
    public static final int MAX_MISSING_SKILLS = 3;
    public static final int MAX_SKILL_NAME = 64;
    public static final int MAX_WHY = 300;
    public static final int MAX_MISSING_BRIEF = 1_000;

    public AgentDraft {
        skills = List.copyOf(skills);
        missingSkills = List.copyOf(missingSkills);
    }

    /** A skill of the workspace the draft follows, and in one line why it fits. */
    public record PickedSkill(UUID id, String name, int version, String why) {
    }

    /** A skill the draft needs that the workspace lacks: a name and a brief, so Tuga can draft it too. */
    public record MissingSkill(String name, String brief) {
    }

    /**
     * Reads the model's answer, the input of its call to {@link DraftPrompt#DRAFT_TOOL}. A skill id the workspace does
     * not offer is left out, so a draft can only point to skills the person can see; anything else that does not fit
     * the agent's limits makes the answer unusable.
     *
     * @throws UnusableDraft with what to tell the model when it is asked once more
     */
    public static AgentDraft read(Map<String, Object> input, List<DraftPrompt.SkillOption> offered) {
        String purpose = DraftText.required(input, "purpose", MAX_PURPOSE);
        String instructions = DraftText.required(input, "instructions", MAX_INSTRUCTIONS);
        Map<UUID, DraftPrompt.SkillOption> byId = new LinkedHashMap<>();
        offered.forEach(skill -> byId.put(skill.id(), skill));
        List<PickedSkill> skills = new ArrayList<>();
        for (Map<String, Object> pick : DraftText.objects(input, "skills")) {
            DraftPrompt.SkillOption skill = byId.remove(DraftText.uuid(pick.get("id")));
            if (skill != null && skills.size() < MAX_SKILLS) {
                skills.add(new PickedSkill(skill.id(), skill.name(), skill.version(),
                        DraftText.cut(DraftText.text(pick.get("why")), MAX_WHY)));
            }
        }
        List<MissingSkill> missing = new ArrayList<>();
        // A missing skill is new: one named like a skill offered, or like another missing one, is left out.
        Set<String> names = new HashSet<>();
        offered.forEach(skill -> names.add(skill.name().toLowerCase(Locale.ROOT)));
        for (Map<String, Object> gap : DraftText.objects(input, "missing_skills")) {
            String name = DraftText.cut(DraftText.text(gap.get("name")), MAX_SKILL_NAME);
            String brief = DraftText.text(gap.get("brief"));
            if (!name.isEmpty() && !brief.isEmpty() && missing.size() < MAX_MISSING_SKILLS
                    && names.add(name.toLowerCase(Locale.ROOT))) {
                missing.add(new MissingSkill(DraftText.cut(name, MAX_SKILL_NAME),
                        DraftText.cut(brief, MAX_MISSING_BRIEF)));
            }
        }
        return new AgentDraft(purpose, instructions, skills, missing);
    }

    /** The same draft without missing skills, for a workspace where Tuga doesn't draft skills. */
    public AgentDraft withoutMissingSkills() {
        return new AgentDraft(purpose, instructions, skills, List.of());
    }
}
