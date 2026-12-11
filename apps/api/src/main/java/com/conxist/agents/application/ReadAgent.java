package com.conxist.agents.application;

import java.util.UUID;

/** One agent of the current workspace. */
public final class ReadAgent {

    private final AgentBook book;

    public ReadAgent(AgentBook book) {
        this.book = book;
    }

    public AgentView get(UUID agentId) {
        return book.view(book.load(agentId));
    }
}
