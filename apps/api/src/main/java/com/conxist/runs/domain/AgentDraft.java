package com.conxist.runs.domain;

import java.util.Map;

/**
 * An agent Tuga drafted (ADR 0029), as the person sees it before creating it: the fields of the agent page's first two
 * sections, which the person can change in the dialog. Nothing of it is kept: creating it is the person's own step.
 * The limits are the agent's (ADR 0010), so a draft can always be saved as it is. Tuga picks no skills and proposes
 * none (owner, 2026-12-01).
 */
public record AgentDraft(String purpose, String instructions) {

    public static final int MAX_PURPOSE = 200;
    public static final int MAX_INSTRUCTIONS = 8_000;

    /**
     * Reads the model's answer, the input of its call to {@link DraftPrompt#DRAFT_TOOL}. Anything that does not fit the
     * agent's limits makes the answer unusable.
     *
     * @throws UnusableDraft with what to tell the model when it is asked once more
     */
    public static AgentDraft read(Map<String, Object> input) {
        return new AgentDraft(DraftText.required(input, "purpose", MAX_PURPOSE),
                DraftText.required(input, "instructions", MAX_INSTRUCTIONS));
    }
}
