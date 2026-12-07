package com.conxist.runs.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.conxist.runs.adapter.model.SpringAiModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.part.MessagePart;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.messages.part.ToolResultPart;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;
import tools.jackson.databind.json.JsonMapper;

/**
 * A test's scripted {@link ModelPort} as a Spring AI chat model: each prompt Spring AI's loop sends is read back into
 * the request ConXist's checks and the scripted model read, and the scripted turn goes back as Spring AI's answer.
 */
final class PortAsSpringAi implements SpringAiModel {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ModelPort port;
    /** False for a chat model whose options don't carry tools, so Spring AI skips its loop on every turn. */
    private final boolean carriesTools;
    /** The request the runner last asked options for: its model, tools and time limit. */
    private ModelPort.Request asked;

    PortAsSpringAi(ModelPort port) {
        this(port, true);
    }

    PortAsSpringAi(ModelPort port, boolean carriesTools) {
        this.port = port;
        this.carriesTools = carriesTools;
    }

    @Override
    public ChatOptions defaultOptions() {
        return carriesTools ? ToolCallingChatOptions.builder().build() : ChatOptions.builder().build();
    }

    @Override
    public ChatModel chatModel(ApiKey key) {
        return new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                return answer(port.next(key, request(prompt)));
            }

            /** Like Claude's and OpenAI's: options that carry tools, so Spring AI keeps them that type (unless told not to). */
            @Override
            public ChatOptions getDefaultOptions() {
                return defaultOptions();
            }

            @Override
            public ChatOptions getOptions() {
                return defaultOptions();
            }
        };
    }

    @Override
    public ToolCallingChatOptions toolOptions(ModelPort.Request request) {
        asked = request;
        return ToolCallingChatOptions.builder().model(request.model().id()).toolCallbacks(request.tools().stream()
                .<ToolCallback>map(spec -> new Described(DefaultToolDefinition.builder().name(spec.name())
                        .description(spec.description()).inputSchema(JSON.writeValueAsString(spec.inputSchema()))
                        .build()))
                .toList()).build();
    }

    @Override
    public RuntimeException modelFailure(RuntimeException thrown) {
        return thrown;
    }

    /** The prompt as ConXist's request: the rules, an earlier chat, the first message, then each turn and its results. */
    private ModelPort.Request request(Prompt prompt) {
        List<Message> messages = prompt.getInstructions();
        String system = ((SystemMessage) messages.get(0)).getText();
        int firstTurn = 1;
        while (firstTurn < messages.size() && !(messages.get(firstTurn) instanceof AssistantMessage said
                && !said.getToolCalls().isEmpty())) {
            firstTurn++;
        }
        List<ModelPort.Said> history = new ArrayList<>();
        for (Message message : messages.subList(1, firstTurn - 1)) {
            history.add(new ModelPort.Said(message instanceof UserMessage, message.getText()));
        }
        String first = ((UserMessage) messages.get(firstTurn - 1)).getText();
        List<ModelPort.Exchange> exchanges = new ArrayList<>();
        for (int i = firstTurn; i + 1 < messages.size(); i += 2) {
            AssistantMessage turn = (AssistantMessage) messages.get(i);
            ToolResponseMessage results = (ToolResponseMessage) messages.get(i + 1);
            exchanges.add(new ModelPort.Exchange(turn(turn), results.getResults().stream().map(PortAsSpringAi::result)
                    .toList()));
        }
        return new ModelPort.Request(asked.model(), system, history, first, exchanges, asked.tools(), asked.timeout());
    }

    @SuppressWarnings("unchecked")
    private static ModelPort.Turn turn(AssistantMessage message) {
        List<ModelPort.ToolCall> calls = message.getToolCalls().stream().map(call -> new ModelPort.ToolCall(call.id(),
                call.name(), (Map<String, Object>) JSON.readValue(call.arguments(), Map.class))).toList();
        return new ModelPort.Turn(message.getText() == null ? "" : message.getText(), calls, ModelPort.Stop.TOOL_USE, 0,
                0, message);
    }

    private static ModelPort.ToolResult result(ToolResultPart part) {
        StringBuilder text = new StringBuilder();
        for (MessagePart content : part.content()) {
            text.append(((TextPart) content).text());
        }
        return new ModelPort.ToolResult(part.id(), text.toString(), part.isError());
    }

    private static ChatResponse answer(ModelPort.Turn turn) {
        AssistantMessage message = AssistantMessage.builder().content(turn.text()).toolCalls(turn.toolCalls().stream()
                .map(call -> new AssistantMessage.ToolCall(call.id(), "function", call.name(),
                        JSON.writeValueAsString(call.input() == null ? Map.of() : call.input())))
                .toList()).build();
        String reason = switch (turn.stop()) {
            case DONE -> "end_turn";
            case TOOL_USE -> "tool_use";
            case REFUSED -> "refusal";
            case CUT_OFF -> "max_tokens";
        };
        return ChatResponse.builder()
                .generations(List.of(new Generation(message, ChatGenerationMetadata.builder().finishReason(reason).build())))
                .metadata(ChatResponseMetadata.builder()
                        .usage(new DefaultUsage(Math.toIntExact(turn.inputTokens()), Math.toIntExact(turn.outputTokens())))
                        .build())
                .build();
    }

    /** A tool as the model sees it; Spring AI must never run it. */
    private record Described(ToolDefinition definition) implements ToolCallback {

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public String call(String toolInput) {
            throw new IllegalStateException("Spring AI tried to run " + definition.name() + " itself");
        }
    }
}
