package com.conxist.runs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SuggestedRulesTest {

    /**
     * The starter sets are in the prompt of every workspace still on them. When this fails, move {@link RunPrompt},
     * {@link TugaPrompt} and {@link DraftPrompt} VERSION, then pin the new fingerprint here.
     */
    @Test
    void the_starter_sets_change_only_with_the_prompt_versions() {
        assertThat(RunPrompt.shortHash(SuggestedRules.guardrails() + "\n\n" + SuggestedRules.writing()))
                .as("SuggestedRules changed: bump RunPrompt, TugaPrompt and DraftPrompt VERSION, then pin this")
                .isEqualTo("4c331f16");
        assertThat(RunPrompt.VERSION).isEqualTo("2026-12-11.1");
        assertThat(TugaPrompt.VERSION).isEqualTo("2026-12-01.1");
        assertThat(DraftPrompt.VERSION).isEqualTo("2026-12-01.1");
    }

    @Test
    void suggestions_to_add_are_not_already_in_the_starter_sets() {
        assertThat(SuggestedRules.MORE_GUARDRAILS).doesNotContainAnyElementsOf(SuggestedRules.GUARDRAILS);
        assertThat(SuggestedRules.MORE_WRITING).doesNotContainAnyElementsOf(SuggestedRules.WRITING);
        assertThat(SuggestedRules.guardrails().length()).isLessThanOrEqualTo(Guardrails.MAX_RULES);
        assertThat(SuggestedRules.writing().length()).isLessThanOrEqualTo(DraftingSettings.MAX_WRITING_RULES);
    }
}
