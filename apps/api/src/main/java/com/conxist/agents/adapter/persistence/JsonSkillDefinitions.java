package com.conxist.agents.adapter.persistence;

import com.conxist.agents.domain.SkillDefinition;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores a skill definition as JSON, in its own shape versioned by {@code v} (see JsonAgentDefinitions). Skills saved
 * before ADR 0051 also hold the tools they listed ({@code needs}); a skill holds no tools now, so that list is ignored
 * when read and dropped when the skill is next saved.
 */
final class JsonSkillDefinitions {

    private static final int SHAPE = 1;

    /** Refuses a field it does not know, so a damaged row fails loudly; only the old {@code needs} is skipped. */
    private final JsonMapper json = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    String write(SkillDefinition definition) {
        return json.writeValueAsString(new Stored(SHAPE, definition.name(), definition.description(),
                definition.instructions()));
    }

    SkillDefinition read(String text) {
        Stored stored = json.readValue(text, Stored.class);
        if (stored.v() != SHAPE) {
            throw new IllegalStateException("Unknown skill definition shape " + stored.v());
        }
        return new SkillDefinition(stored.name(), stored.description(), stored.instructions());
    }

    @JsonIgnoreProperties({"needs"})
    record Stored(int v, String name, String description, String instructions) {
    }
}
