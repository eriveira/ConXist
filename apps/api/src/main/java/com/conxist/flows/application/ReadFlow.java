package com.conxist.flows.application;

import java.util.UUID;

public final class ReadFlow {

    private final FlowBook book;

    public ReadFlow(FlowBook book) {
        this.book = book;
    }

    public FlowView get(UUID flowId) {
        return book.view(book.load(flowId));
    }
}
