package com.conxist.agents.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.agents.domain.AgentDefinition;
import com.conxist.agents.domain.AgentStatus;

/**
 * An agent as its page shows it.
 *
 * @param problems what stops it from running, as stable codes; empty when it is ready
 * @param skills   the skills it follows that this workspace can use; a skill left out of it is missing
 */
public record AgentView(
        UUID id,
        AgentStatus status,
        long revision,
        AgentDefinition definition,
        List<String> problems,
        List<FollowedSkill> skills,
        Instant createdAt,
        Instant updatedAt) {
}
