package com.conxist.runs.application;

import java.time.Clock;
import java.util.List;
import com.conxist.knowledge.KnowledgeSearch;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.RuleViolation;
import com.conxist.platform.WorkspaceVariables;
import com.conxist.runs.domain.Guardrails;
import com.conxist.runs.domain.KnowledgePrompt;
import com.conxist.runs.domain.RunOutcome;

/**
 * Answers a question on the Knowledge page (ADR 0070): the search finds the passages closest to it, and Tuga's model
 * writes an answer from them alone, pointing to each by its number. No tool is offered; nothing is kept, and a
 * follow-up sends the conversation so far again.
 */
public final class KnowledgeAnswers {

    private static final System.Logger log = System.getLogger(KnowledgeAnswers.class.getName());
    /** The most earlier questions and answers a follow-up sends back. */
    public static final int MAX_EARLIER = 10;

    private final KnowledgeSearch search;
    private final Tuga tuga;
    private final LlmProviders providers;
    private final WorkspaceRunLimits limits;
    private final WorkspaceGuardrails guardrails;
    private final CurrentWorkspace workspace;
    private final WorkspaceVariables variables;
    private final RunTools tools;
    private final Clock clock;
    private final ToolRunner runner;

    public KnowledgeAnswers(KnowledgeSearch search, Tuga tuga, LlmProviders providers, WorkspaceRunLimits limits,
            WorkspaceGuardrails guardrails, CurrentWorkspace workspace, WorkspaceVariables variables, RunTools tools,
            Clock clock, ToolRunner runner) {
        this.search = search;
        this.tuga = tuga;
        this.providers = providers;
        this.limits = limits;
        this.guardrails = guardrails;
        this.workspace = workspace;
        this.variables = variables;
        this.tools = tools;
        this.clock = clock;
        this.runner = runner;
    }

    /**
     * Answers {@code question}, after the {@code earlier} questions and answers of the same conversation. When the
     * search finds nothing, no model is called and the answer is null.
     */
    public KnowledgeAnswer ask(String question, List<Tuga.ChatMessage> earlier) {
        if (earlier.size() > MAX_EARLIER * 2) {
            throw new RuleViolation("knowledge.conversation-too-long", "This conversation is too long. Ask a new question.");
        }
        KnowledgeSearch.Found found = search.search(question, 0);
        if (!found.ready()) {
            throw new RuleViolation("knowledge.no-embedding-key",
                    "Connect OpenAI in Settings, LLM providers, to search meetings.");
        }
        if (found.passages().isEmpty()) {
            return new KnowledgeAnswer(RunOutcome.ANSWERED, null, List.of(), List.of(), null, 0);
        }
        if (!providers.anyConnected()) {
            throw new RuleViolation("knowledge.no-model-key",
                    "No LLM provider is connected. Connect one in Settings, LLM providers.");
        }
        LlmProviders.Call call = providers.callFor(tuga.modelOf(tuga.saved().settings()), "Knowledge")
                .orElseThrow(() -> new RuleViolation("knowledge.model-unavailable",
                        "The model that answers can't be used now. Pick another in Settings, Tuga."));
        Guardrails rules = guardrails.current();
        String passages = KnowledgePrompt.passages(found.passages());
        ToolLoop.Ended ended = new ToolLoop(new ToolLoop.Setup("Knowledge", found.passages().size() + " passages",
                workspace.id(), call, limits.current(), rules, new RunTools.Scope(List.of(), List.of()),
                KnowledgePrompt.system(rules, variables.of(workspace.id())),
                earlier.stream().map(message -> new ModelPort.Said(message.fromPerson(), message.text())).toList(),
                KnowledgePrompt.message(question, found.passages()), passages,
                earlier.stream().filter(message -> !message.fromPerson()).map(Tuga.ChatMessage::text).toList(),
                KnowledgePrompt.VERSION), tools, clock, runner).run();
        log.log(System.Logger.Level.INFO, "Workspace {0}: knowledge answer from {1} passages, {2}", workspace.id(),
                found.passages().size(), ended.outcome());
        return new KnowledgeAnswer(ended.outcome(), ended.answer(), found.passages(), ended.requestsFound(),
                call.choice().id(), ended.millis());
    }

    /**
     * An answer, with the passages its numbers point to (number n is the n-th passage).
     *
     * @param answer the answer as plain text, or null when nothing was found or the model stopped without one
     */
    public record KnowledgeAnswer(RunOutcome outcome, String answer, List<KnowledgeSearch.Passage> passages,
            List<TestRunResult.FoundRequest> requestsFound, String model, long millis) {

        public KnowledgeAnswer {
            passages = List.copyOf(passages);
            requestsFound = List.copyOf(requestsFound);
        }
    }
}
