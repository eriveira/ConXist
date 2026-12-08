package com.conxist.agents.application;

import java.time.Instant;
import java.util.UUID;
import com.conxist.agents.domain.AgentStatus;
import com.conxist.agents.domain.SkillSource;

/**
 * A skill as the list and an agent's Add menu show it: what its draft says, and its newest version.
 */
public record SkillSummary(
        UUID id,
        String name,
        String description,
        SkillSource source,
        AgentStatus status,
        int publishedVersion,
        boolean draftPublished,
        Instant updatedAt) {
}
