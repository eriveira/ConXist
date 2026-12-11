package com.conxist.agents.application;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.agents.domain.Skill;

/** Skills kept in memory, workspace by workspace, as JdbcSkillRepository keeps them. */
final class InMemorySkills implements SkillRepository {

    private final Map<UUID, Skill> skills = new HashMap<>();

    @Override
    public boolean insertIfNameFree(Skill skill) {
        if (nameTaken(skill.workspaceId(), skill.definition().name(), skill.id())) {
            return false;
        }
        skills.put(skill.id(), skill);
        return true;
    }

    @Override
    public boolean update(Skill skill, long expectedRevision) {
        Skill current = skills.get(skill.id());
        if (current == null || current.revision() != expectedRevision) {
            return false;
        }
        skills.put(skill.id(), skill);
        return true;
    }

    @Override
    public boolean delete(UUID workspaceId, UUID skillId, long expectedRevision) {
        Skill current = skills.get(skillId);
        if (current == null || !current.workspaceId().equals(workspaceId) || current.revision() != expectedRevision) {
            return false;
        }
        skills.remove(skillId);
        return true;
    }

    @Override
    public Optional<Skill> find(UUID workspaceId, UUID skillId) {
        return Optional.ofNullable(skills.get(skillId)).filter(s -> s.workspaceId().equals(workspaceId));
    }

    @Override
    public List<Skill> findAll(UUID workspaceId) {
        return skills.values().stream().filter(s -> s.workspaceId().equals(workspaceId))
                .sorted(Comparator.comparing(Skill::updatedAt).reversed()).toList();
    }

    @Override
    public boolean nameTaken(UUID workspaceId, String name, UUID except) {
        return skills.values().stream().anyMatch(s -> s.workspaceId().equals(workspaceId)
                && !s.id().equals(except) && s.definition().name().equalsIgnoreCase(name));
    }

}
