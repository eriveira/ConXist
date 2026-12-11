package com.conxist.agents.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.platform.RuleViolation;
import org.junit.jupiter.api.Test;

class AgentTest {

    private static final AgentModel MODEL = new AgentModel("anthropic", "claude-sonnet-5-5", AgentModel.Effort.MEDIUM);

    private static final Instant NOW = Instant.parse("2026-11-20T12:00:00Z");
    private static final Instant LATER = NOW.plus(Duration.ofMinutes(5));

    private final Agent agent = Agent.create(UUID.randomUUID(), UUID.randomUUID(),
            new AgentDefinition("Summarizer", "Summarizes a meeting.", "Summarize the meeting.", List.of(),
                    List.of(AgentTool.GET_TRANSCRIPT), MODEL, List.of()), NOW);

    @Test
    void a_new_agent_is_active_at_revision_one() {
        assertThat(agent.revision()).isEqualTo(1);
        assertThat(agent.status()).isEqualTo(AgentStatus.ACTIVE);
    }

    @Test
    void a_change_moves_the_revision_and_saving_the_same_definition_changes_nothing() {
        Agent edited = agent.withDefinition(renamed(agent.definition(), "Short summary"), LATER);

        assertThat(edited.definition().name()).isEqualTo("Short summary");
        assertThat(edited.revision()).isEqualTo(2);
        assertThat(edited.updatedAt()).isEqualTo(LATER);
        assertThat(agent.withDefinition(agent.definition(), LATER)).isSameAs(agent);
    }

    @Test
    void an_agent_without_instructions_or_a_model_cannot_run() {
        Agent blank = Agent.create(UUID.randomUUID(), UUID.randomUUID(),
                new AgentDefinition("Blank", "", " ", List.of(), List.of(), null, List.of()), NOW);

        assertThat(blank.definition().problems()).containsExactly("instructions-required", "model-required");
    }

    @Test
    void an_archived_agent_cannot_change_until_it_comes_back() {
        Agent archived = agent.archive(LATER);

        assertThatThrownBy(() -> archived.withDefinition(renamed(agent.definition(), "New"), LATER))
                .isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo("agent.archived");
        assertThat(archived.unarchive(LATER).withDefinition(renamed(agent.definition(), "New"), LATER).definition().name())
                .isEqualTo("New");
    }

    @Test
    void the_definition_trims_counts_characters_and_removes_repeats() {
        AgentDefinition definition = new AgentDefinition("  Résumé 🤖 ", " Purpose ", "Do it.  \n", List.of(),
                List.of(AgentTool.GET_TRANSCRIPT, AgentTool.GET_TRANSCRIPT), null, List.of());

        assertThat(definition.name()).isEqualTo("Résumé 🤖");
        assertThat(definition.purpose()).isEqualTo("Purpose");
        assertThat(definition.instructions()).isEqualTo("Do it.");
        assertThat(definition.tools()).containsExactly(AgentTool.GET_TRANSCRIPT);
        assertThat(definition.model()).isNull();
        assertThat(definition.problems()).contains("model-required");
        assertThat(new AgentDefinition("🤖".repeat(60), "", "", null, null, null, List.of()).name())
                .hasSize(120);
    }

    @Test
    void the_definition_refuses_what_is_too_long() {
        assertCode(() -> new AgentDefinition(" ", "", "", null, null, null, List.of()),
                "agent.name-required");
        assertCode(() -> new AgentDefinition("x".repeat(61), "", "", null, null, null, List.of()),
                "agent.name-too-long");
        assertCode(() -> new AgentDefinition("A", "x".repeat(201), "", null, null, null, List.of()),
                "agent.purpose-too-long");
        assertCode(() -> new AgentDefinition("A", "", "x".repeat(8_001), null, null, null, List.of()),
                "agent.instructions-too-long");
    }

    @Test
    void an_empty_agent_has_only_its_name_and_model_and_needs_instructions() {
        AgentDefinition empty = AgentDefinition.empty(" Mine ", MODEL);

        assertThat(empty.name()).isEqualTo("Mine");
        assertThat(empty.instructions()).isEmpty();
        assertThat(empty.tools()).isEmpty();
        assertThat(empty.model()).isEqualTo(MODEL);
        assertThat(empty.problems()).containsExactly("instructions-required");
    }

    @Test
    void every_tool_only_reads_until_the_approval_runtime_exists() {
        // A tool that changes something needs a person's approval when it runs (TOOL_CALLING_STANDARDS.md §3); that
        // runtime does not exist yet, so adding one must fail here first.
        assertThat(AgentTool.values()).allMatch(AgentTool::readOnly);
        assertCode(() -> new AgentModel(" ", "claude-sonnet-5-5", AgentModel.Effort.LOW), "agent.model-invalid");
        assertCode(() -> new AgentModel("anthropic", "x".repeat(101), AgentModel.Effort.LOW), "agent.model-invalid");
        assertCode(() -> new AgentModel("anthropic", "claude-sonnet-5-5", null), "agent.model-invalid");
        assertThat(new AgentModel(" anthropic ", " claude-sonnet-5-5 ", AgentModel.Effort.LOW).model())
                .isEqualTo("claude-sonnet-5-5");
        assertThat(AgentTool.values()).extracting(AgentTool::toolName).allMatch(name -> name.startsWith("conxist."));
    }

    private static AgentDefinition renamed(AgentDefinition definition, String name) {
        return new AgentDefinition(name, definition.purpose(), definition.instructions(), definition.skills(),
                definition.tools(), definition.model(), definition.mcpTools());
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo(code);
    }
}
