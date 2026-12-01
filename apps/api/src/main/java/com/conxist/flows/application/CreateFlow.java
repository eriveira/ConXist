package com.conxist.flows.application;

import java.util.UUID;
import com.conxist.flows.domain.Flow;

/** Starts a flow with a name and, if the person wants, what it does. It opens on an empty canvas. */
public final class CreateFlow {

    private final FlowBook book;

    public CreateFlow(FlowBook book) {
        this.book = book;
    }

    public FlowView create(String name, String description) {
        Flow flow = Flow.create(UUID.randomUUID(), book.workspaceId(), name, description, book.clock().instant());
        return book.inTransaction(() -> {
            if (!book.flows().insertIfNameFree(flow)) {
                throw FlowBook.nameTaken(flow.name());
            }
            return book.view(flow);
        });
    }
}
