package com.conxist.flows.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.agents.AgentCards.AgentCard;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;

/** The workspace's flows, the most recently changed first. */
public final class ListFlows {

    private final FlowBook book;

    public ListFlows(FlowBook book) {
        this.book = book;
    }

    public List<FlowSummary> list() {
        Map<UUID, AgentCard> cards = book.cards();
        return book.flows().findAll(book.workspaceId()).stream()
                .map(flow -> new FlowSummary(flow.id(), flow.name(), flow.description(),
                        flow.draft().boxes().stream().filter(box -> box.kind() == BoxKind.START).findFirst()
                                .map(box -> box.start().on()).orElse(null),
                        (int) flow.draft().boxes().stream().map(Box::kind).filter(BoxKind.AGENT::equals).count(),
                        FlowBook.problems(flow, cards).size(), flow.revision(), flow.updatedAt()))
                .toList();
    }
}
