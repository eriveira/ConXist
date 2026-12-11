package com.conxist.agents.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.agents.domain.AgentStatus;
import com.conxist.agents.domain.SkillDefinition;
import com.conxist.agents.domain.SkillSource;

/**
 * A skill as its page shows it.
 *
 * @param problems what stops agents from following it, as stable codes; empty when it is ready
 */
public record SkillView(
        UUID id,
        SkillSource source,
        AgentStatus status,
        long revision,
        SkillDefinition definition,
        List<String> problems,
        Instant createdAt,
        Instant updatedAt) {
}
