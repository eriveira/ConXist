package com.conxist.runs.application;

import java.time.Duration;
import java.util.List;

/**
 * What drives a run's turns: asks the model, hands each tool call to ConXist's checks, and asks again. Spring AI's tool
 * runner does it, with ConXist's checks plugged in (ADR 0047; the adapter's {@code SpringAiToolRunner}). The
 * {@link Gate} decides every turn and every call: the runner only carries them.
 */
public interface ToolRunner {

    /**
     * Runs turns until the gate ends the run by throwing {@link Stop}. A model's {@link ModelPort.Timeout} and
     * {@link ModelPort.Failure} pass through unchanged.
     *
     * @param first the run's first request; its exchanges are empty and its timeout is unused
     */
    void run(ModelPort model, ApiKey key, ModelPort.Request first, Gate gate);

    /** ConXist's checks, which every runner must call in this order: before each turn, after it, then its calls. */
    interface Gate {

        /** Before each model call: the time the call may take, or {@link Stop} when a run limit is reached. */
        Duration beforeTurn();

        /** After each model call; {@link Stop} when the run ends with this turn (answered, declined, cut off, tool limit). */
        void afterTurn(ModelPort.Turn turn);

        /** Each tool call of the turn through ConXist's checks, in order; the results go back to the model. */
        List<ModelPort.ToolResult> call(ModelPort.Turn turn);

        /** Which run this is, for the log: who runs, in which workspace, on which model. Never customer text. */
        default String run() {
            return "a run";
        }
    }

    /** Thrown by the gate when the run has ended; the runner stops and returns. Carries no customer text. */
    final class Stop extends RuntimeException {
        public Stop() {
            super("The run ended.", null, false, false);
        }
    }
}
