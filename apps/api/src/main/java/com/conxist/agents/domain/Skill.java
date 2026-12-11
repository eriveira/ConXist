package com.conxist.agents.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A skill the team keeps in one workspace: what it says, as the person last saved it. There are no versions (ADR
 * 0066): every agent that follows the skill follows what is saved.
 *
 * @param revision goes up by one on every change, so a stale editor cannot overwrite a newer definition
 */
public record Skill(
        UUID id,
        UUID workspaceId,
        SkillSource source,
        SkillDefinition definition,
        long revision,
        AgentStatus status,
        Instant createdAt,
        Instant updatedAt) {

    public static Skill create(UUID id, UUID workspaceId, SkillSource source, SkillDefinition definition,
            Instant now) {
        return new Skill(id, workspaceId, source, definition, 1, AgentStatus.ACTIVE, now, now);
    }

    /** Replaces the definition. Saving the same one again changes nothing, so an autosave cannot invent a change. */
    public Skill withDefinition(SkillDefinition changed, Instant now) {
        requireActive();
        if (changed.equals(definition)) {
            return this;
        }
        return new Skill(id, workspaceId, source, changed, revision + 1, status, createdAt, now);
    }

    /** Takes it off the list of skills to add. Agents that follow it keep it. */
    public Skill archive(Instant now) {
        return status == AgentStatus.ARCHIVED ? this
                : new Skill(id, workspaceId, source, definition, revision + 1, AgentStatus.ARCHIVED, createdAt, now);
    }

    public Skill unarchive(Instant now) {
        return status == AgentStatus.ACTIVE ? this
                : new Skill(id, workspaceId, source, definition, revision + 1, AgentStatus.ACTIVE, createdAt, now);
    }

    private void requireActive() {
        if (status == AgentStatus.ARCHIVED) {
            throw new InvalidSkill("archived", "This skill is archived. Bring it back to change it.");
        }
    }
}
