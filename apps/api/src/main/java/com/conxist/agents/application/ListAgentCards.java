package com.conxist.agents.application;

import java.util.Comparator;
import java.util.List;
import com.conxist.agents.AgentCards;
import com.conxist.agents.domain.AgentStatus;

/** The workspace's agents as other modules list them: name, newest version, archived or not. */
public final class ListAgentCards implements AgentCards {

    private final AgentBook book;

    public ListAgentCards(AgentBook book) {
        this.book = book;
    }

    @Override
    public List<AgentCard> all() {
        return book.agents().findAll(book.workspaceId()).stream()
                .map(agent -> new AgentCard(agent.id(), agent.draft().name(), agent.publishedVersion(),
                        agent.status() == AgentStatus.ARCHIVED))
                .sorted(Comparator.comparing(AgentCard::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }
}
