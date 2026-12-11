package com.conxist.agents.adapter.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.conxist.agents.domain.AgentModel;
import org.junit.jupiter.api.Test;

class JsonAgentDefinitionsTest {

    private final JsonAgentDefinitions definitions = new JsonAgentDefinitions();

    @Test
    void an_agent_saved_before_skills_existed_reads_as_following_none() {
        String saved = """
                {"v":1,"name":"Summary","purpose":"Sums up","instructions":"Sum it up.","knowledgeSources":[],
                "tools":["GET_TRANSCRIPT"],"model":"FAST","style":"PRECISE","accepts":["TRANSCRIPT"],
                "givesBack":"SUMMARY","limits":{"maxSteps":6,"timeoutSeconds":120,"maxToolCalls":10}}
                """;

        var definition = definitions.read(saved);

        assertThat(definition.skills()).isEmpty();
        assertThat(definition.name()).isEqualTo("Summary");
        assertThat(definition.model()).isNull();
        assertThat(definitions.read(definitions.write(definition))).isEqualTo(definition);
    }

    @Test
    void an_agent_keeps_its_provider_model_and_effort() {
        String saved = """
                {"v":1,"name":"Summary","purpose":"","instructions":"Sum it up.","knowledgeSources":[],"skills":[],
                "tools":[],"provider":"anthropic","model":"claude-haiku-5-5","effort":"LOW","style":"PRECISE",
                "accepts":["TRANSCRIPT"],"givesBack":"SUMMARY",
                "limits":{"maxSteps":6,"timeoutSeconds":120,"maxToolCalls":10}}
                """;

        var definition = definitions.read(saved);

        assertThat(definition.model()).isEqualTo(new AgentModel("anthropic", "claude-haiku-5-5", AgentModel.Effort.LOW));
        assertThat(definitions.read(definitions.write(definition))).isEqualTo(definition);
    }

    @Test
    void a_rewritten_agent_drops_the_fields_removed_from_the_agent_page() {
        String saved = """
                {"v":1,"name":"Summary","purpose":"","instructions":"Sum it up.","knowledgeSources":["x"],"skills":[],
                "tools":[],"provider":"anthropic","model":"claude-haiku-5-5","effort":"LOW","style":"CREATIVE",
                "accepts":["TRANSCRIPT"],"givesBack":"SUMMARY",
                "limits":{"maxSteps":6,"timeoutSeconds":120,"maxToolCalls":10}}
                """;

        String written = definitions.write(definitions.read(saved));

        assertThat(written).contains("\"v\":2").doesNotContain("style").doesNotContain("knowledgeSources")
                .doesNotContain("givesBack").doesNotContain("limits").doesNotContain("accepts");
    }

    @Test
    void an_agent_keeps_its_storage_and_one_saved_before_storage_reads_as_none() {
        var definition = new com.conxist.agents.domain.AgentDefinition("Digest", "", "Write it.", java.util.List.of(),
                java.util.List.of(), null, java.util.List.of(), new com.conxist.agents.domain.StorageAccess(
                        java.util.List.of("read_file", "write_file"), java.util.List.of("notes/"),
                        java.util.List.of("agents/")));

        assertThat(definitions.read(definitions.write(definition))).isEqualTo(definition);
        String saved = """
                {"v":2,"name":"Summary","purpose":"","instructions":"Sum it up.","skills":[],"tools":[],
                "provider":null,"model":null,"effort":null,"mcpTools":[]}
                """;
        assertThat(definitions.read(saved).storage()).isEqualTo(com.conxist.agents.domain.StorageAccess.NONE);
        assertThat(definitions.write(definitions.read(saved))).doesNotContain("storage\":{");
    }

    @Test
    void a_skill_pinned_to_a_version_reads_as_followed_and_drops_the_number_when_saved() {
        String saved = """
                {"v":2,"name":"Summary","purpose":"","instructions":"Sum it up.",
                "skills":[{"skillId":"00000000-0000-0000-0000-0000000000a1","version":3}],"tools":[],
                "provider":null,"model":null,"effort":null,"mcpTools":[]}
                """;

        var definition = definitions.read(saved);

        assertThat(definition.skills()).containsExactly(java.util.UUID.fromString(
                "00000000-0000-0000-0000-0000000000a1"));
        assertThat(definitions.write(definition)).doesNotContain("version");
    }
}
