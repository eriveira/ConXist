package com.conxist.agents.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.agents.AgentBrief;
import com.conxist.agents.AgentBriefs;
import com.conxist.agents.domain.Agent;
import com.conxist.agents.domain.AgentDefinition;
import com.conxist.agents.domain.AgentModel;
import com.conxist.agents.domain.AgentStatus;
import com.conxist.agents.domain.AgentTool;
import com.conxist.agents.domain.McpToolPick;
import com.conxist.agents.domain.StorageAccess;
import com.conxist.agents.domain.Skill;

/**
 * An agent as it is saved, for a run. Each skill is read as it is saved now, in this workspace only (ADR 0011, ADR
 * 0066); a skill this workspace cannot use is left out and shows as a problem, so the run refuses the agent.
 */
public final class ReadAgentBriefs implements AgentBriefs {

    private final AgentBook book;
    private final SkillBook skills;

    public ReadAgentBriefs(AgentBook book, SkillBook skills) {
        this.book = book;
        this.skills = skills;
    }

    @Override
    public Optional<AgentBrief> find(UUID agentId) {
        return book.agents().find(book.workspaceId(), agentId).map(this::brief);
    }

    @Override
    public List<String> usingModel(String provider, String model) {
        return book.agents().findAll(book.workspaceId()).stream()
                .filter(agent -> agent.status() != AgentStatus.ARCHIVED)
                .map(Agent::definition)
                .filter(definition -> definition.model() != null
                        && definition.model().provider().equals(provider)
                        && definition.model().model().equals(model))
                .map(AgentDefinition::name)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    @Override
    public List<McpToolUse> mcpToolUses() {
        List<McpToolUse> uses = new ArrayList<>();
        for (Agent agent : book.agents().findAll(book.workspaceId())) {
            for (McpToolPick pick : agent.definition().mcpTools()) {
                uses.add(new McpToolUse(pick.serverId(), pick.tool(), agent.id(), agent.definition().name(),
                        agent.status() == AgentStatus.ARCHIVED));
            }
        }
        return List.copyOf(uses);
    }

    @Override
    public List<StorageUse> storageUses() {
        List<StorageUse> uses = new ArrayList<>();
        for (Agent agent : book.agents().findAll(book.workspaceId())) {
            StorageAccess access = agent.definition().storage();
            if (!access.equals(StorageAccess.NONE)) {
                uses.add(new StorageUse(agent.id(), agent.definition().name(),
                        agent.status() == AgentStatus.ARCHIVED, access.tools(), access.read(), access.write()));
            }
        }
        return List.copyOf(uses);
    }

    private AgentBrief brief(Agent agent) {
        AgentDefinition definition = agent.definition();
        Optional<AgentModel> model = Optional.ofNullable(definition.model());
        List<AgentBrief.Skill> followed = definition.skills().stream()
                .flatMap(skillId -> skills.find(skillId).stream())
                .map(ReadAgentBriefs::skill)
                .toList();
        return new AgentBrief(agent.id(), definition.name(), definition.purpose(), definition.instructions(),
                definition.tools().stream().map(AgentTool::toolName).toList(),
                model.map(AgentModel::provider).orElse(null), model.map(AgentModel::model).orElse(null),
                model.map(m -> m.effort().name()).orElse(null), followed, book.problems(definition),
                agent.status() == AgentStatus.ARCHIVED,
                definition.mcpTools().stream().map(pick -> new AgentBrief.McpTool(pick.serverId(), pick.tool()))
                        .toList(),
                new AgentBrief.Storage(definition.storage().tools(), definition.storage().read(),
                        definition.storage().write()));
    }

    private static AgentBrief.Skill skill(Skill skill) {
        return new AgentBrief.Skill(skill.id(), skill.definition().name(), skill.source().name(),
                skill.definition().instructions());
    }
}
