package com.conxist.agents.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.agents.domain.AgentModel;
import com.conxist.agents.domain.AgentStatus;

/**
 * An agent as the list shows it, with the skills it follows so a skill can show who uses it, and its model so Settings
 * can show which agents use each one (null when none is picked).
 *
 * @param ready whether nothing stops it from running
 */
public record AgentSummary(
        UUID id,
        String name,
        String purpose,
        AgentStatus status,
        boolean ready,
        AgentModel model,
        List<UUID> skills,
        Instant updatedAt) {
}
