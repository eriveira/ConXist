package com.conxist.runs.adapter.model;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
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
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.core.Ordered;

/**
 * What drives every run's turns (ADR 0047): Spring AI's own tool runner (ChatClient and its
 * {@link ToolCallingAdvisor}), with ConXist's checks plugged in at its two hooks. {@link TurnChecks} wraps every model
 * call of the loop with the checks before and after a turn; {@link CheckedTools} is the {@link ToolCallingManager} that
 * hands each turn's calls to ConXist's checks instead of running them. Spring AI never runs a tool itself: the tools it is handed still refuse to.
 *
 * <p>Spring AI ends its loop without a word when it can't read a call's options as tool options: it returns the turn
 * that asked for tools as if it were the answer. The checks already passed that turn, so the runner recovers: it hands
 * the turn's calls to the checks, as Spring AI should have, and starts Spring AI's loop again from there. Each recovery
 * is logged and counted. The checks' limits still end the run, so a recovery can't loop for ever. Only that cause is
 * recovered: Spring AI may also stop on purpose (a confirmation, a limit, a tool's own answer), and that decision is
 * never overridden; any other stop fails closed.
 */
public final class SpringAiToolRunner implements ToolRunner {

    /** Outside Spring AI's tool advisor, so it runs once per model call of the loop. */
    private static final int TOOLS_ORDER = Ordered.HIGHEST_PRECEDENCE + 1_000;
    private static final int TURN_ORDER = TOOLS_ORDER + 1;
    private static final System.Logger log = System.getLogger(SpringAiToolRunner.class.getName());
    private final Function<ModelPort, SpringAiModel> providers;
    private final AtomicLong recoveries = new AtomicLong();

    /** For each model port, the provider Spring AI calls; ConXist's providers are both (ClaudeModel, OpenAiModel). */
    public SpringAiToolRunner(Function<ModelPort, SpringAiModel> providers) {
        this.providers = providers;
    }

    public SpringAiToolRunner() {
        this(port -> (SpringAiModel) port);
    }

    /**
     * The runner for these providers, checked at startup: each one's chat model must take tool options, or Spring AI
     * would skip its loop on every turn and each run would live on recoveries.
     */
    public static SpringAiToolRunner checked(List<ModelPort> ports) {
        for (ModelPort port : ports) {
            if (!(port instanceof SpringAiModel provider)) {
                throw new IllegalStateException(port.provider() + " can't run on Spring AI's tool runner");
            }
            ChatOptions defaults = provider.defaultOptions();
            // ChatClient starts every call from the chat model's options, mutated: Spring AI loops only on tool options.
            if (!(defaults instanceof ToolCallingChatOptions)
                    || !(defaults.mutate() instanceof ToolCallingChatOptions.Builder)) {
                throw new IllegalStateException(port.provider() + "'s chat options don't carry tools ("
                        + defaults.getClass().getSimpleName() + "): Spring AI would skip its tool loop");
            }
        }
        return new SpringAiToolRunner();
    }

    /** How many times since startup Spring AI ended its loop early and the runner carried the run on. */
    public long recoveries() {
        return recoveries.get();
    }

    @Override
    public void run(ModelPort model, ApiKey key, ModelPort.Request first, Gate gate) {
        SpringAiModel provider = providers.apply(model);
        ChatClient client = ChatClient.builder(provider.chatModel(key)).build();
        Where where = new Where();
        List<Message> messages = SpringAiTurns.messages(first);
        try {
            while (true) {
                client.prompt(new Prompt(messages, provider.toolOptions(first)))
                        .advisors(ToolCallingAdvisor.builder().toolCallingManager(new CheckedTools(gate, where))
                                .advisorOrder(TOOLS_ORDER).build(), new TurnChecks(gate, provider, first, where))
                        .call().chatClientResponse();
                messages = recover(where, gate);
            }
        } catch (Stop ended) {
            // The gate ended the run; it holds how.
        }
    }

    /**
     * Spring AI returned without the checks ending the run. Only a turn that asked for tools, passed the checks and was
     * never handed over because Spring AI could not read its options as tool options can be carried on; anything else
     * fails closed, never as an answer.
     */
    private List<Message> recover(Where where, Gate gate) {
        ModelPort.Turn stopped = where.unhanded;
        if (stopped == null || where.toolOptions) {
            throw new IllegalStateException("Spring AI's tool runner stopped before ConXist's checks ended the run");
        }
        where.unhanded = null;
        long count = recoveries.incrementAndGet();
        log.log(System.Logger.Level.WARNING, "Spring AI ended its tool loop after a turn of {0} that asked for {1} tool "
                + "call(s); ConXist carried the run on (recovery {2,number,#} since startup)",
                gate.run(), stopped.toolCalls().size(), count);
        return continued(where.instructions, stopped, gate.call(stopped));
    }

    /** What was sent, the turn, and its results: the conversation Spring AI's loop would have gone on with. */
    private static List<Message> continued(List<Message> sent, ModelPort.Turn turn,
            List<ModelPort.ToolResult> results) {
        List<Message> history = new ArrayList<>(sent);
        history.add((Message) turn.providerState());
        history.add(SpringAiTurns.results(turn, results));
        return history;
    }

    /**
     * Where Spring AI's loop is: what the last call sent, whether Spring AI could read its options as tool options, and
     * a tool turn the checks passed that waits for its calls.
     */
    private static final class Where {
        private List<Message> instructions = List.of();
        private boolean toolOptions;
        private ModelPort.Turn unhanded;
    }

    /** ConXist's checks before and after each model call of Spring AI's loop. */
    private static final class TurnChecks implements CallAdvisor {

        private final Gate gate;
        private final SpringAiModel provider;
        private final ModelPort.Request first;
        private final Where where;

        TurnChecks(Gate gate, SpringAiModel provider, ModelPort.Request first, Where where) {
            this.gate = gate;
            this.provider = provider;
            this.first = first;
            this.where = where;
        }

        @Override
        public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
            Duration left = gate.beforeTurn();
            // Each call gets the time the run has left.
            ToolCallingChatOptions options = provider.toolOptions(new ModelPort.Request(first.model(), first.system(),
                    first.history(), first.firstMessage(), List.of(), first.tools(), left));
            ChatClientRequest timed = request.mutate()
                    .prompt(new Prompt(request.prompt().getInstructions(), options)).build();
            ChatClientResponse response;
            ModelPort.Turn turn;
            try {
                response = chain.nextCall(timed);
                ChatResponse answer = response.chatResponse();
                if (answer == null) {
                    throw new IllegalStateException("Spring AI returned no answer");
                }
                turn = provider.read(answer);
            } catch (Stop ended) {
                throw ended;
            } catch (RuntimeException failure) {
                // An answer that can't be read is a failed call the person can read, never an empty answer.
                throw provider.modelFailure(failure);
            }
            gate.afterTurn(turn);
            where.instructions = timed.prompt().getInstructions();
            // What Spring AI's tool advisor read to decide whether to loop: the options it was handed, not ours.
            where.toolOptions = request.prompt().getOptions() instanceof ToolCallingChatOptions;
            where.unhanded = turn.stop() == ModelPort.Stop.TOOL_USE ? turn : null;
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
        private final Where where;

        CheckedTools(Gate gate, Where where) {
            this.gate = gate;
            this.where = where;
        }

        @Override
        public List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions options) {
            return options.getToolCallbacks().stream().map(ToolCallback::getToolDefinition).toList();
        }

        @Override
        public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse response) {
            // The turn the checks passed, read once: a tool step with no such turn waiting fails closed.
            ModelPort.Turn turn = where.unhanded;
            if (turn == null) {
                throw new IllegalStateException("Spring AI asked for a tool step ConXist's checks did not pass");
            }
            where.unhanded = null;
            return ToolExecutionResult.builder()
                    .conversationHistory(continued(prompt.getInstructions(), turn, gate.call(turn))).build();
        }
    }
}
