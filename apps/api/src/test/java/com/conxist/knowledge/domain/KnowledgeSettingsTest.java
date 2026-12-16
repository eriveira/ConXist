package com.conxist.knowledge.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import com.conxist.platform.RuleViolation;
import org.junit.jupiter.api.Test;

class KnowledgeSettingsTest {

    private static final List<String> MODELS = List.of("text-embedding-3-small", "text-embedding-3-large");

    @Test
    void defaults_start_on_the_first_model_with_the_sizes_the_mock_shows() {
        KnowledgeSettings defaults = KnowledgeSettings.defaults(MODELS);

        assertThat(defaults).isEqualTo(new KnowledgeSettings("text-embedding-3-small", 400, 1, 10, 0.3, true));
        assertThat(defaults.checked(MODELS)).isEqualTo(defaults);
    }

    @Test
    void each_value_outside_its_limits_is_refused_with_its_own_code() {
        assertCode(new KnowledgeSettings("ada", 400, 1, 10, 0.3, true), "knowledge.model-unknown");
        assertCode(new KnowledgeSettings("text-embedding-3-small", 100, 1, 10, 0.3, true), "knowledge.passage-size");
        assertCode(new KnowledgeSettings("text-embedding-3-small", 400, 4, 10, 0.3, true), "knowledge.overlap");
        assertCode(new KnowledgeSettings("text-embedding-3-small", 400, 1, 21, 0.3, true), "knowledge.results");
        assertCode(new KnowledgeSettings("text-embedding-3-small", 400, 1, 10, 1.5, true), "knowledge.lowest-match");
    }

    @Test
    void the_recipe_changes_with_what_changes_the_passages_and_not_with_how_they_are_searched() {
        KnowledgeSettings base = KnowledgeSettings.defaults(MODELS);

        assertThat(new KnowledgeSettings(base.model(), 400, 1, 5, 0.6, true).recipe()).isEqualTo(base.recipe());
        assertThat(new KnowledgeSettings(base.model(), 600, 1, 10, 0.3, true).recipe()).isNotEqualTo(base.recipe());
        assertThat(new KnowledgeSettings("text-embedding-3-large", 400, 1, 10, 0.3, true).recipe())
                .isNotEqualTo(base.recipe());
        assertThat(new KnowledgeSettings(base.model(), 400, 1, 10, 0.3, false).recipe()).isNotEqualTo(base.recipe());
    }

    private static void assertCode(KnowledgeSettings settings, String code) {
        assertThatThrownBy(() -> settings.checked(MODELS)).isInstanceOf(RuleViolation.class)
                .extracting(error -> ((RuleViolation) error).code()).isEqualTo(code);
    }
}
