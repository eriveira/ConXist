package com.conxist.runs.application;

import java.time.Clock;
import java.util.List;
import java.util.function.Consumer;
import java.util.UUID;
import com.conxist.agents.AgentBrief;
import com.conxist.agents.AgentBriefs;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.platform.WorkspaceVariables;
import com.conxist.runs.AgentRuns;
import com.conxist.runs.domain.Guardrails;
import com.conxist.runs.domain.RunLimits;
import com.conxist.runs.domain.RunPrompt;

/**
 * Runs a published version of an agent for a flow (ADR 0054) in ConXist's run loop, like a test run (ADR 0012), with
 * only ConXist's own tools that read: nobody watches a flow's run, so nothing changes and nothing leaves ConXist until
 * a person allows it.
 */
public final class RunPublishedAgent implements AgentRuns {

    private final AgentBriefs agents;
    private final RunTools tools;
    private final LlmProviders providers;
    private final WorkspaceRunLimits limits;
    private final WorkspaceGuardrails guardrails;
    private final CurrentWorkspace workspace;
    private final WorkspaceVariables variables;
    private final Clock clock;
    private final ToolRunner runner;

    public RunPublishedAgent(AgentBriefs agents, RunTools tools, LlmProviders providers, WorkspaceRunLimits limits,
            WorkspaceGuardrails guardrails, CurrentWorkspace workspace, WorkspaceVariables variables, Clock clock,
            ToolRunner runner) {
        this.agents = agents;
        this.tools = tools;
        this.providers = providers;
        this.limits = limits;
        this.guardrails = guardrails;
        this.workspace = workspace;
        this.variables = variables;
        this.clock = clock;
        this.runner = runner;
    }

    @Override
    public Result run(UUID agentId, int version, String title, String text, Consumer<Step> onStep) {
        AgentBrief agent = agents.version(agentId, version)
                .orElseThrow(() -> new NotFound("flow-run.agent-missing", "This agent or version no longer exists."));
        if (agent.archived()) {
            throw new RuleViolation("flow-run.agent-archived", "This agent is archived.");
        }
        if (agent.provider() != null && providers.refused(agent.provider())) {
            throw new RuleViolation("run.key-refused",
                    "The provider refused this workspace's key. Test or replace it in Settings, LLM providers.");
        }
        if (!agent.problems().isEmpty()) {
            throw new RuleViolation("flow-run.agent-not-ready",
                    "This version can't run now: " + String.join(", ", agent.problems()) + ".");
        }
        LlmProviders.Call call = providers.callFor(agent).orElseThrow(() -> new RuleViolation("run.no-model-key",
                "No LLM provider is connected. Connect one in Settings, LLM providers."));
        if (text == null || text.isBlank()) {
            throw new RuleViolation("flow-run.nothing-handed", "Nothing reached this agent to work on.");
        }
        Guardrails rules = guardrails.current();
        RunLimits runLimits = limits.current();
        RunTools.Scope all = tools.scopeFor(agent, runLimits);
        RunTools.Scope scope = all.inFlow();
        String system = RunPrompt.system(agent, ToolLoop.descriptions(tools, scope), variables.of(workspace.id()),
                rules);
        String named = title == null || title.isBlank() ? "Text" : title.strip();
        ToolLoop.Ended ended = new ToolLoop(new ToolLoop.Setup("agent " + agent.id() + " v" + version, "flow",
                workspace.id(), call, runLimits, rules, scope, system, List.of(),
                // Nothing is handed by a person here, so the copy guard covers the text too.
                RunPrompt.firstMessage(named, text), "", List.of(text), RunPrompt.version(rules)), tools, clock,
                runner, step -> onStep.accept(step(step))).run();
        return new Result(ended.outcome().name(), ended.answer(), call.choice().id(), ended.steps().stream()
                .map(RunPublishedAgent::step).toList(), all.leftOutInFlow(), ended.requestsFound().size(), ended.toolCalls(), ended.millis());
    }

    private static Step step(TestRunResult.Step step) {
        return new Step(step.kind(), step.name(), step.ok(), step.refusal() == null ? null : step.refusal().reason(),
                step.millis());
    }
}
