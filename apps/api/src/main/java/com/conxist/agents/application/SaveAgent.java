package com.conxist.agents.application;

import java.util.UUID;
import com.conxist.agents.domain.Agent;
import com.conxist.agents.domain.AgentDefinition;

/** Saves the agent as the person edits it. What is saved is what runs next (ADR 0066). */
public final class SaveAgent {

    private final AgentBook book;

    public SaveAgent(AgentBook book) {
        this.book = book;
    }

    public AgentView save(UUID agentId, long expectedRevision, AgentDefinition definition) {
        return book.inTransaction(() -> {
            Agent agent = book.load(agentId, expectedRevision);
            Agent changed = agent.withDefinition(definition, book.clock().instant());
            book.save(agent, changed);
            return book.view(changed);
        });
    }
}
