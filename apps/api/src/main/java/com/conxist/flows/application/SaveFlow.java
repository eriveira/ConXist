package com.conxist.flows.application;

import java.util.UUID;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowGraph;

/** Saves the flow as the person edits it: its name, what it does, and the drawing. */
public final class SaveFlow {

    private final FlowBook book;

    public SaveFlow(FlowBook book) {
        this.book = book;
    }

    public FlowView save(UUID flowId, long expectedRevision, String name, String description, FlowGraph draft) {
        return book.inTransaction(() -> {
            Flow flow = book.load(flowId, expectedRevision);
            Flow changed = flow.change(name, description, draft, book.clock().instant());
            book.save(flow, changed);
            return book.view(changed);
        });
    }
}
