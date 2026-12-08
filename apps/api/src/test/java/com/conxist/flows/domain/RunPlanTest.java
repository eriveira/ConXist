package com.conxist.flows.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RunPlanTest {

    private static final UUID AGENT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private final FlowGraph graph = new FlowGraph(List.of(
            Box.source("src", 20, 100, SourceSettings.source(UUID.randomUUID())),
            Box.agent("a", 260, 100, new AgentStep(AGENT, 1)),
            Box.agent("b", 260, 300, new AgentStep(AGENT, 1)),
            Box.agent("join", 500, 200, new AgentStep(AGENT, 1))),
            List.of(new Line("src", "a"), new Line("src", "b"), new Line("a", "join"), new Line("b", "join")));
    private final RunPlan plan = new RunPlan(graph);

    @Test
    void sources_start_then_boxes_whose_inputs_are_all_done() {
        Map<String, BoxState> states = states(BoxState.WAITING, BoxState.WAITING, BoxState.WAITING, BoxState.WAITING);
        assertThat(plan.ready(states)).containsExactly("src");

        states.put("src", BoxState.DONE);
        assertThat(plan.ready(states)).containsExactly("a", "b");

        states.put("a", BoxState.DONE);
        states.put("b", BoxState.RUNNING);
        assertThat(plan.ready(states)).isEmpty();
        assertThat(plan.waitingFor("join", states)).containsExactly("b");

        states.put("b", BoxState.DONE);
        assertThat(plan.ready(states)).containsExactly("join");
    }

    @Test
    void a_box_after_one_that_failed_is_blocked() {
        Map<String, BoxState> states = states(BoxState.DONE, BoxState.DONE, BoxState.FAILED, BoxState.WAITING);

        assertThat(plan.ready(states)).isEmpty();
        assertThat(plan.blocked(states)).contains(new RunPlan.Blocked("join", "b"));
    }

    @Test
    void a_saved_file_is_named_after_the_meeting_and_date_and_gets_the_time_when_taken() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 8, 9, 5);

        assertThat(SaveName.of(SaveSettings.EMPTY, at, "Product", "Sprint 14 / planning: \u0007notes"))
                .isEqualTo("2026-12-08 Sprint 14 - planning: notes.md");
        assertThat(SaveName.of(new SaveSettings(null, "{flow} {time}.txt", null), at, "Product", null))
                .isEqualTo("Product 09-05.txt");
        assertThat(SaveName.of(SaveSettings.EMPTY, at, "Product", null)).isEqualTo("2026-12-08 Flow run.md");
        assertThat(SaveName.withTime("2026-12-08 Kickoff.md", at)).isEqualTo("2026-12-08 Kickoff 09-05.md");
        assertThat(SaveName.withTime("notes", at)).isEqualTo("notes 09-05");
    }

    private static Map<String, BoxState> states(BoxState src, BoxState a, BoxState b, BoxState join) {
        Map<String, BoxState> states = new LinkedHashMap<>();
        states.put("src", src);
        states.put("a", a);
        states.put("b", b);
        states.put("join", join);
        return states;
    }
}
