package com.conxist.runs.adapter.model;

import com.conxist.runs.application.ApiKey;
import com.conxist.runs.application.ModelPort;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/** A provider as Spring AI's tool runner needs it: the chat model for a key, a turn's options, and its failures. */
public interface SpringAiModel {

    /** The chat model that calls the provider with this key; ConXist builds its client (ADR 0024). */
    ChatModel chatModel(ApiKey key);

    /**
     * The options its chat models start from, the same for every key and without one: checked at startup, since
     * Spring AI's tool loop runs only when they make tool options.
     */
    ChatOptions defaultOptions();

    /** The provider's answer as a turn; an answer with no content at all is an empty one (ADR 0024). */
    default ModelPort.Turn read(ChatResponse answer) {
        return SpringAiTurns.turnOrEmpty(answer);
    }

    /** The request's model, effort, time limit and tools, as the provider is sent them. */
    ToolCallingChatOptions toolOptions(ModelPort.Request request);

    /** What the person sees when a call fails, as {@link ModelPort.Failure} or {@link ModelPort.Timeout}. */
    RuntimeException modelFailure(RuntimeException thrown);
}
