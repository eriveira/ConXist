package com.conxist.runs.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import com.conxist.platform.RuleViolation;
import org.junit.jupiter.api.Test;

class DraftingSettingsTest {

    private static final Instant EARLIER = Instant.parse("2026-11-28T10:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    @Test
    void conxists_guide_saved_as_it_is_counts_as_conxists_so_it_keeps_getting_updates() {
        DraftingSettings settings = new DraftingSettings(true, null, null, null, true, true, "",
                "  " + DraftPrompt.DEFAULT_GUIDE.replace("\n", "\r\n  ") + " ", EARLIER);

        assertThat(settings.guideEdited()).isFalse();
        assertThat(settings.guideChangedAt()).isNull();
        assertThat(DraftPrompt.version(settings)).isEqualTo(DraftPrompt.VERSION);
    }

    @Test
    void an_edited_guide_keeps_its_date_until_its_text_changes_and_logs_a_fingerprint() {
        DraftingSettings before = edited("Keep drafts short.", EARLIER);

        assertThat(edited("Keep drafts short.", null).savedOver(before, NOW).guideChangedAt()).isEqualTo(EARLIER);
        assertThat(edited("Keep drafts very short.", null).savedOver(before, NOW).guideChangedAt()).isEqualTo(NOW);
        assertThat(DraftPrompt.version(before)).startsWith(DraftPrompt.VERSION + "+workspace-guide-").hasSize(
                DraftPrompt.VERSION.length() + "+workspace-guide-".length() + 8);
    }

    @Test
    void limits_are_checked_and_off_or_unticked_drafts_nothing() {
        assertCode(() -> new DraftingSettings(true, null, null, null, true, true, "x".repeat(2_001), "", null),
                "drafting.rules-too-long");
        assertCode(() -> new DraftingSettings(true, null, null, null, true, true, "", "x".repeat(6_001), null),
                "drafting.guide-too-long");
        assertCode(() -> new DraftingSettings(true, "anthropic", null, "LOW", true, true, "", "", null),
                "drafting.model-incomplete");
        assertThat(new DraftingSettings(false, null, null, null, true, true, "", "", null).allows(DraftKind.AGENT))
                .isFalse();
        assertThat(new DraftingSettings(true, null, null, null, true, false, "\0 Be brief. ", "", null))
                .satisfies(s -> assertThat(s.allows(DraftKind.SKILL)).isFalse())
                .satisfies(s -> assertThat(s.writingRules()).isEqualTo("Be brief."));
    }

    @Test
    void a_workspace_starts_on_conxists_suggested_writing_rules_until_it_saves_its_own() {
        assertThat(DraftingSettings.DEFAULT.writingRulesEdited()).isFalse();
        assertThat(DraftingSettings.DEFAULT.writingRules()).isEqualTo(SuggestedRules.writing());

        DraftingSettings same = new DraftingSettings(true, null, null, null, true, true,
                SuggestedRules.writing().replace("\n", "\r\n "), "", null);
        assertThat(same.ownWritingRules()).isNull();

        DraftingSettings cleared = new DraftingSettings(true, null, null, null, true, true, " ", "", null);
        assertThat(cleared.writingRulesEdited()).isTrue();
        assertThat(cleared.writingRules()).isEmpty();
        assertThat(cleared.savedOver(DraftingSettings.DEFAULT, NOW).ownWritingRules()).isEmpty();
    }

    private static DraftingSettings edited(String guide, Instant at) {
        return new DraftingSettings(true, null, null, null, true, true, "", guide, at);
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo(code);
    }
}
