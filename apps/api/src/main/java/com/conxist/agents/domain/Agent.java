package com.conxist.agents.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * An agent of one workspace: what it is, as the person last saved it. There are no versions (ADR 0066): what is saved
 * is what runs, in Try it and in flows.
 *
 * @param revision goes up by one on every change, so a stale editor cannot overwrite a newer definition
 */
public record Agent(
        UUID id,
        UUID workspaceId,
        AgentDefinition definition,
        long revision,
        AgentStatus status,
        Instant createdAt,
        Instant updatedAt) {

    public static Agent create(UUID id, UUID workspaceId, AgentDefinition definition, Instant now) {
        return new Agent(id, workspaceId, definition, 1, AgentStatus.ACTIVE, now, now);
    }

    /** Replaces the definition. Saving the same one again changes nothing, so an autosave cannot invent a change. */
    public Agent withDefinition(AgentDefinition changed, Instant now) {
        requireActive();
        if (changed.equals(definition)) {
            return this;
        }
        return new Agent(id, workspaceId, changed, revision + 1, status, createdAt, now);
    }

    /** Takes it off the list of agents in use. It can come back. */
    public Agent archive(Instant now) {
        return status == AgentStatus.ARCHIVED ? this
                : new Agent(id, workspaceId, definition, revision + 1, AgentStatus.ARCHIVED, createdAt, now);
    }

    public Agent unarchive(Instant now) {
        return status == AgentStatus.ACTIVE ? this
                : new Agent(id, workspaceId, definition, revision + 1, AgentStatus.ACTIVE, createdAt, now);
    }

    private void requireActive() {
        if (status == AgentStatus.ARCHIVED) {
            throw new InvalidAgent("archived", "This agent is archived. Bring it back to change it.");
        }
    }
}
