package com.conxist.runs.application;

import com.conxist.runs.adapter.model.SpringAiToolRunner;

/**
 * The trial of 2026-12-07: every test run test, the attack tests among them, again with Spring AI's tool runner
 * driving the turns (ChatClient and its tool advisor) and ConXist's checks plugged into it. The scripted model answers
 * through a Spring AI chat model ({@link PortAsSpringAi}), so the same script and the same checks hold both ways.
 */
class StartTestRunOnSpringAiTest extends StartTestRunTest {

    @Override
    ToolRunner runner() {
        return new SpringAiToolRunner(PortAsSpringAi::new);
    }
}
