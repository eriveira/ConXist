package com.conxist.runs.domain;

import java.util.Map;

/**
 * A skill Tuga drafted (ADR 0029), as the person sees it before creating it. The limits are the SKILL.md format's
 * (ADR 0011), so a draft can always be saved as it is.
 */
public record SkillDraft(String description, String instructions) {

    public static final int MAX_DESCRIPTION = 1_024;
    public static final int MAX_INSTRUCTIONS = 20_000;

    /**
     * Reads the model's answer, the input of its call to {@link DraftPrompt#DRAFT_TOOL}.
     *
     * @throws UnusableDraft with what to tell the model when it is asked once more
     */
    public static SkillDraft read(Map<String, Object> input) {
        return new SkillDraft(DraftText.required(input, "description", MAX_DESCRIPTION),
                DraftText.required(input, "instructions", MAX_INSTRUCTIONS));
    }
}
