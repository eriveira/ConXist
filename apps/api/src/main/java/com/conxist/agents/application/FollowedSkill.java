package com.conxist.agents.application;

import java.util.UUID;
import com.conxist.agents.domain.SkillSource;

/**
 * A skill an agent follows, as it is saved now (ADR 0066).
 *
 * @param ready whether the skill has what an agent needs to follow it (a description and instructions)
 */
public record FollowedSkill(UUID skillId, String name, String description, SkillSource source, boolean ready) {
}
