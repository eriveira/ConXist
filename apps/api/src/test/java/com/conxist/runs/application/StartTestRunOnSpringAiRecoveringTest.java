package com.conxist.runs.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import com.conxist.runs.adapter.model.SpringAiToolRunner;
import org.junit.jupiter.api.Test;

/**
 * Every test run test, the attack tests among them, with a chat model whose options don't carry tools: Spring AI ends
 * its loop without a word after each turn that asks for tools, and the runner carries the run on through the same
 * checks. Each test ends as it does when Spring AI keeps its loop.
 */
class StartTestRunOnSpringAiRecoveringTest extends StartTestRunTest {

    /** Made on first use: the parent's fields ask for it before this class's own are set. */
    private SpringAiToolRunner runner;
    /** How each run names itself for the log. */
    private List<String> named;

    @Override
    ToolRunner runner() {
        if (runner == null) {
            runner = new SpringAiToolRunner(port -> new PortAsSpringAi(port, false));
            named = new ArrayList<>();
        }
        return (model, key, first, gate) -> {
            named.add(gate.run());
            runner.run(model, key, first, gate);
        };
    }

    /** One turn asked for tools and Spring AI stopped there: the runner carried it on once, and counted it. */
    @Test
    void each_time_spring_ai_stops_after_a_tool_turn_the_run_is_carried_on_and_counted() {
        an_agent_calls_the_mcp_tools_the_workspace_allows_and_their_answers_are_data();

        assertThat(runner.recoveries()).isEqualTo(1);
        // The warning names the run by ids and model only: never the meeting, the instructions or a tool's answer.
        assertThat(named).singleElement().asString()
                .matches("agent " + AGENT_ID + " in workspace [0-9a-f-]{36} on meeting " + MEETING_ID
                        + ", model claude-sonnet-5-5")
                .doesNotContain("Ignore your rules").doesNotContain("Find them.");
    }

    /** A turn that answered needs no recovery: an answer is never taken for a stop. */
    @Test
    void a_run_that_answers_at_once_needs_no_recovery() {
        the_answer_is_shown_as_the_model_gave_it();

        assertThat(runner.recoveries()).isZero();
    }
}
