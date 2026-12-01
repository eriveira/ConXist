package com.conxist.flows.application;

import java.util.UUID;

/** Deletes a flow for good. The agents it ran stay as they are. */
public final class DeleteFlow {

    private final FlowBook book;

    public DeleteFlow(FlowBook book) {
        this.book = book;
    }

    public void delete(UUID flowId, long expectedRevision) {
        book.inTransaction(() -> {
            book.load(flowId, expectedRevision);
            if (!book.flows().delete(book.workspaceId(), flowId, expectedRevision)) {
                throw FlowBook.changed();
            }
            return null;
        });
    }
}
