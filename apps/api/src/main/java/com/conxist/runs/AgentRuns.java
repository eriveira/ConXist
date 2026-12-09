package com.conxist.runs;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Runs a published version of an agent of the current workspace once, for another module, such as a flow (ADR 0054).
 * It is the same run as Try it (the workspace's limits, Guardrails, copy guard and {@code report_request}), with one
 * difference: nobody watches it, so the tools that change things are left out and only reading tools are offered.
 */
public interface AgentRuns {

    /**
     * @param title what the text is, such as a meeting's title
     * @param text  the text handed to the agent, as data
     * @param onStep told of each step as it ends, for a live log
     * @throws com.conxist.platform.RuleViolation when the agent can't run now, with a stable code
     * @throws com.conxist.platform.NotFound      when the agent or the version is not in the workspace
     */
    Result run(UUID agentId, int version, String title, String text, Consumer<Step> onStep);

    /**
     * @param outcome      ANSWERED, DECLINED, CUT_OFF, STEP_LIMIT, TOOL_LIMIT or TIME_LIMIT
     * @param answer       the answer as text, or null when the run stopped without one
     * @param model        the model the run called
     * @param steps        what the run did, in order
     * @param leftOut      the tools that change things the agent has on, which this run did not offer
     * @param requestsFound how many things the data asked to be done, which the run did not do (ADR 0025)
     */
    record Result(String outcome, String answer, String model, List<Step> steps, List<String> leftOut,
            int requestsFound, int toolCalls, long millis) {

        public Result {
            steps = List.copyOf(steps);
            leftOut = List.copyOf(leftOut);
        }

        public boolean answered() {
            return "ANSWERED".equals(outcome) && answer != null && !answer.isBlank();
        }
    }

    /**
     * @param kind    MODEL or TOOL
     * @param name    the model id or the tool's name
     * @param ok      false when the call failed or ConXist refused it
     * @param refused why ConXist did not send a tool call (COPIES_SOURCE or TOO_LONG), else null
     */
    record Step(String kind, String name, boolean ok, String refused, long millis) {
    }
}
