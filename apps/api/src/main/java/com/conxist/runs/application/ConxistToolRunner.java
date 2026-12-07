package com.conxist.runs.application;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** ConXist's own loop (ADR 0024): one model turn at a time, each turn's calls through the gate, then the next turn. */
final class ConxistToolRunner implements ToolRunner {

    @Override
    public void run(ModelPort model, ApiKey key, ModelPort.Request first, Gate gate) {
        List<ModelPort.Exchange> exchanges = new ArrayList<>();
        try {
            while (true) {
                Duration left = gate.beforeTurn();
                ModelPort.Turn turn = model.next(key, new ModelPort.Request(first.model(), first.system(),
                        first.history(), first.firstMessage(), List.copyOf(exchanges), first.tools(), left));
                gate.afterTurn(turn);
                exchanges.add(new ModelPort.Exchange(turn, gate.call(turn)));
            }
        } catch (Stop ended) {
            // The gate ended the run; it holds how.
        }
    }
}
