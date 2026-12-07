package com.conxist.runs.adapter.model;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.util.List;
import com.conxist.runs.application.ModelPort;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.ChatOptions;

/** The startup check: the API does not start on a provider Spring AI's tool loop would skip. */
class SpringAiToolRunnerTest {

    @Test
    void a_provider_spring_ai_cannot_drive_stops_the_api_from_starting() {
        ModelPort plain = port(ModelPort.class);

        assertThatThrownBy(() -> SpringAiToolRunner.checked(List.of(plain)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("can't run on Spring AI's tool runner");
    }

    @Test
    void a_provider_whose_options_carry_no_tools_stops_the_api_from_starting() {
        ModelPort noTools = port(NoTools.class);

        assertThatThrownBy(() -> SpringAiToolRunner.checked(List.of(noTools)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("would skip its tool loop");
    }

    /** A provider whose chat options are plain ones, as a test's or a future library's could be. */
    interface NoTools extends ModelPort, SpringAiModel {
    }

    private static ModelPort port(Class<? extends ModelPort> type) {
        return (ModelPort) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) ->
                switch (method.getName()) {
                    case "provider" -> "test";
                    case "defaultOptions" -> ChatOptions.builder().build();
                    case "toString" -> "test provider";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

}
