package com.conxist.flows.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowVersion;

/** The workspace's flows, the most recently changed first. */
public final class ListFlows {

    private final FlowBook book;

    public ListFlows(FlowBook book) {
        this.book = book;
    }

    public List<FlowSummary> list() {
        List<Flow> flows = book.flows().findAll(book.workspaceId());
        FlowBook.Uses uses = book.uses(flows);
        Map<UUID, FlowVersion> live = book.versions().live(book.workspaceId());
        return flows.stream()
                .map(flow -> {
                    FlowVersion version = live.get(flow.id());
                    return new FlowSummary(flow.id(), flow.name(), flow.description(),
                            flow.draft().runs().on(), count(flow.draft().boxes(), BoxKind.SOURCE),
                            count(flow.draft().boxes(), BoxKind.AGENT), FlowBook.problems(flow, uses).size(),
                            version == null ? 0 : version.number(),
                            version == null || !version.graph().sameWork(flow.draft()), flow.revision(),
                            flow.updatedAt());
                })
                .toList();
    }

    private static int count(List<Box> boxes, BoxKind kind) {
        return (int) boxes.stream().map(Box::kind).filter(kind::equals).count();
    }
}
