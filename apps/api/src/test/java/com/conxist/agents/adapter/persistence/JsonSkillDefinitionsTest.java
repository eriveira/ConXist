package com.conxist.agents.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.conxist.agents.domain.SkillDefinition;
import org.junit.jupiter.api.Test;

class JsonSkillDefinitionsTest {

    private final JsonSkillDefinitions definitions = new JsonSkillDefinitions();

    @Test
    void a_skill_saved_with_the_tools_it_listed_reads_as_text_only_and_saves_without_them() {
        String saved = """
                {"v":1,"name":"Summary","description":"When summing up.","instructions":"Sum it up.",
                "needs":["GET_TRANSCRIPT","LIST_MEETINGS"]}
                """;

        SkillDefinition definition = definitions.read(saved);

        assertThat(definition).isEqualTo(new SkillDefinition("Summary", "When summing up.", "Sum it up."));
        assertThat(definitions.write(definition)).doesNotContain("needs");
        assertThat(definitions.read(definitions.write(definition))).isEqualTo(definition);
    }

    @Test
    void only_the_old_tool_list_is_skipped_and_any_other_field_it_does_not_know_is_refused() {
        assertThatThrownBy(() -> definitions.read("""
                {"v":1,"name":"Summary","description":"","instructions":"Sum it up.","tools":["X"]}
                """)).isInstanceOf(RuntimeException.class);
    }
}
