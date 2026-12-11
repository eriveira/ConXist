package com.conxist.flows.application;

import java.util.List;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.Flow;

/** The workspace's flows, the most recently changed first. */
public final class ListFlows {

    private final FlowBook book;

    public ListFlows(FlowBook book) {
        this.book = book;
    }

    public List<FlowSummary> list() {
        List<Flow> flows = book.flows().findAll(book.workspaceId());
        FlowBook.Uses uses = book.uses(flows);
        return flows.stream()
                .map(flow -> new FlowSummary(flow.id(), flow.name(), flow.description(),
                        flow.graph().runs().on(), count(flow.graph().boxes(), BoxKind.SOURCE),
                        count(flow.graph().boxes(), BoxKind.AGENT), FlowBook.problems(flow, uses).size(),
                        flow.revision(), flow.updatedAt()))
                .toList();
    }

    private static int count(List<Box> boxes, BoxKind kind) {
        return (int) boxes.stream().map(Box::kind).filter(kind::equals).count();
    }
}
