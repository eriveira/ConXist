package com.conxist.runs.adapter.model;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import com.conxist.runs.application.ApiKey;
import com.conxist.runs.application.ModelPort;
import com.conxist.runs.application.ToolRunner;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.core.Ordered;

/**
 * The trial of 2026-12-07: Spring AI's own tool runner drives the turns (ChatClient and its {@link ToolCallingAdvisor}),
 * with ConXist's checks plugged in at its two hooks. {@link TurnChecks} wraps every model call of the loop with the
 * checks before and after a turn; {@link CheckedTools} is the {@link ToolCallingManager} that hands each turn's calls to
 * ConXist's checks instead of running them. Spring AI never runs a tool itself: the tools it is handed still refuse to.
 */
public final class SpringAiToolRunner implements ToolRunner {

    /** Outside Spring AI's tool advisor, so it runs once per model call of the loop. */
    private static final int TOOLS_ORDER = Ordered.HIGHEST_PRECEDENCE + 1_000;
    private static final int TURN_ORDER = TOOLS_ORDER + 1;
    private final Function<ModelPort, SpringAiModel> providers;

    /** For each model port, the provider Spring AI calls; ConXist's providers are both (ClaudeModel, OpenAiModel). */
    public SpringAiToolRunner(Function<ModelPort, SpringAiModel> providers) {
        this.providers = providers;
    }

    public SpringAiToolRunner() {
        this(port -> (SpringAiModel) port);
    }

    @Override
    public void run(ModelPort model, ApiKey key, ModelPort.Request first, Gate gate) {
        SpringAiModel provider = providers.apply(model);
        ChatClient client = ChatClient.builder(provider.chatModel(key)).build();
        try {
            client.prompt(new Prompt(SpringAiTurns.messages(first), provider.toolOptions(first)))
                    .advisors(ToolCallingAdvisor.builder().toolCallingManager(new CheckedTools(gate))
                            .advisorOrder(TOOLS_ORDER).build(), new TurnChecks(gate, provider, first))
                    .call().chatClientResponse();
        } catch (Stop ended) {
            // The gate ended the run; it holds how.
            return;
        }
        // Spring AI ends its loop on its own when it can't read the options as tool options: fail closed, never as an answer.
        throw new IllegalStateException("Spring AI's tool runner stopped before ConXist's checks ended the run");
    }

    /** ConXist's checks before and after each model call of Spring AI's loop. */
    private static final class TurnChecks implements CallAdvisor {

        private final Gate gate;
        private final SpringAiModel provider;
        private final ModelPort.Request first;

        TurnChecks(Gate gate, SpringAiModel provider, ModelPort.Request first) {
            this.gate = gate;
            this.provider = provider;
            this.first = first;
        }

        @Override
        public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
            Duration left = gate.beforeTurn();
            // Each call gets the time the run has left, as in ConXist's own loop.
            ToolCallingChatOptions options = provider.toolOptions(new ModelPort.Request(first.model(), first.system(),
                    first.history(), first.firstMessage(), List.of(), first.tools(), left));
            ChatClientRequest timed = request.mutate()
                    .prompt(new Prompt(request.prompt().getInstructions(), options)).build();
            ChatClientResponse response;
            try {
                response = chain.nextCall(timed);
            } catch (Stop ended) {
                throw ended;
            } catch (RuntimeException failure) {
                throw provider.modelFailure(failure);
            }
            ChatResponse answer = response.chatResponse();
            if (answer == null) {
                throw new IllegalStateException("Spring AI returned no answer");
            }
            gate.afterTurn(SpringAiTurns.turnOrEmpty(answer));
            return response;
        }

        @Override
        public String getName() {
            return "ConXist turn checks";
        }

        @Override
        public int getOrder() {
            return TURN_ORDER;
        }
    }

    /** Spring AI's tool step, done by ConXist's checks: nothing reaches a tool without them. */
    private static final class CheckedTools implements ToolCallingManager {

        private final Gate gate;

        CheckedTools(Gate gate) {
            this.gate = gate;
        }

        @Override
        public List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions options) {
            return options.getToolCallbacks().stream().map(ToolCallback::getToolDefinition).toList();
        }

        @Override
        public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse response) {
            ModelPort.Turn turn = SpringAiTurns.turnOrEmpty(response);
            List<ModelPort.ToolResult> results = gate.call(turn);
            List<Message> history = new ArrayList<>(prompt.getInstructions());
            history.add((Message) turn.providerState());
            history.add(SpringAiTurns.results(turn, results));
            return ToolExecutionResult.builder().conversationHistory(history).build();
        }
    }
}
