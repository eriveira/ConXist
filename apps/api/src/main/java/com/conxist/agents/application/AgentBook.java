package com.conxist.agents.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import com.conxist.agents.AgentMcpTools;
import com.conxist.agents.AgentModels;
import com.conxist.agents.AgentStorage;
import com.conxist.agents.domain.Agent;
import com.conxist.agents.domain.AgentDefinition;
import com.conxist.agents.domain.InvalidAgent;
import com.conxist.agents.domain.StorageAccess;
import com.conxist.agents.domain.ToolSwitch;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import com.conxist.platform.UnitOfWork;

/** What every agent use case shares: finding an agent of the current workspace, saving it safely, and its view. */
public final class AgentBook {

    /** Reported when a skill the agent follows is not one this workspace can use. */
    static final String SKILL_MISSING = "skill-missing";
    /** Reported when a skill the agent follows lacks what an agent needs to follow it (ADR 0066). */
    static final String SKILL_NOT_READY = "skill-not-ready";
    /** Reported when the agent's provider is not connected or no longer offers its model. */
    static final String MODEL_UNAVAILABLE = "model-unavailable";
    /** Reported when an MCP tool the agent uses is gone from its server or no longer allowed (ADR 0017). */
    static final String MCP_TOOL_UNAVAILABLE = "mcp-tool-unavailable";
    static final String STORAGE_UNAVAILABLE = "storage-unavailable";
    /** Reported when one of ConXist's own tools the agent uses is switched off for agents (ADR 0040). */
    static final String CONXIST_TOOL_UNAVAILABLE = "conxist-tool-unavailable";

    private final AgentRepository agents;
    private final CurrentWorkspace workspace;
    private final SkillBook skills;
    private final AgentModels models;
    private final AgentMcpTools mcpTools;
    private final AgentStorage storage;
    private final ToolSwitchesRepository switches;
    private final UnitOfWork unitOfWork;
    private final Clock clock;

    public AgentBook(AgentRepository agents, CurrentWorkspace workspace, SkillBook skills, AgentModels models,
            AgentMcpTools mcpTools, AgentStorage storage, ToolSwitchesRepository switches, UnitOfWork unitOfWork,
            Clock clock) {
        this.switches = switches;
        this.storage = storage;
        this.agents = agents;
        this.workspace = workspace;
        this.skills = skills;
        this.models = models;
        this.mcpTools = mcpTools;
        this.unitOfWork = unitOfWork;
        this.clock = clock;
    }

    AgentModels models() {
        return models;
    }

    AgentRepository agents() {
        return agents;
    }

    Clock clock() {
        return clock;
    }

    UUID workspaceId() {
        return workspace.id();
    }

    <T> T inTransaction(Supplier<T> work) {
        return unitOfWork.inTransaction(work);
    }

    Agent load(UUID agentId) {
        return agents.find(workspace.id(), agentId)
                .orElseThrow(() -> new NotFound("agent.not-found", "This agent no longer exists."));
    }

    /** Loads the agent as the person last saw it; refuses when it has changed since, for example in another tab. */
    Agent load(UUID agentId, long expectedRevision) {
        Agent agent = load(agentId);
        if (agent.revision() != expectedRevision) {
            throw changed();
        }
        return agent;
    }

    /** Saves a changed agent, keeping names unique in the workspace. Saving an unchanged agent does nothing. */
    void save(Agent before, Agent after) {
        if (after == before) {
            return;
        }
        String name = after.definition().name();
        if (agents.nameTaken(after.workspaceId(), name, after.id())) {
            throw nameTaken(name);
        }
        if (!agents.update(after, before.revision())) {
            throw changed();
        }
    }

    /**
     * What stops the agent from running: its own rules, then a model that can't run, then MCP tools the workspace no
     * longer allows, then skills it follows that are gone or not ready.
     */
    List<String> problems(AgentDefinition definition) {
        return problems(definition, followedSkills(definition));
    }

    private List<String> problems(AgentDefinition definition, List<FollowedSkill> followed) {
        List<String> problems = new ArrayList<>(definition.problems());
        if (definition.model() != null && !models.available(definition.model().provider(), definition.model().model())) {
            problems.add(MODEL_UNAVAILABLE);
        }
        if (definition.mcpTools().stream().anyMatch(pick -> !mcpTools.allowed(pick.serverId(), pick.tool()))) {
            problems.add(MCP_TOOL_UNAVAILABLE);
        }
        if (!storageAllowed(definition.storage())) {
            problems.add(STORAGE_UNAVAILABLE);
        }
        // A tool switched off for agents (ADR 0040).
        if (!definition.tools().isEmpty()) {
            var saved = switches.find(workspaceId());
            if (definition.tools().stream().anyMatch(tool -> !saved.getOrDefault(tool, ToolSwitch.ON).agents())) {
                problems.add(CONXIST_TOOL_UNAVAILABLE);
            }
        }
        if (followed.size() < definition.skills().size()) {
            problems.add(SKILL_MISSING);
        }
        if (followed.stream().anyMatch(skill -> !skill.ready())) {
            problems.add(SKILL_NOT_READY);
        }
        return List.copyOf(problems);
    }

    /**
     * Whether the workspace still allows every storage tool the agent picked and every folder it reaches (ADR 0037). An
     * agent that picked a tool needs a folder to use it on.
     */
    private boolean storageAllowed(StorageAccess access) {
        if (access.picksNoTool()) {
            return access.readable().isEmpty();
        }
        return !access.readable().isEmpty() && access.tools().stream().allMatch(storage::allowsTool)
                && access.read().stream().allMatch(folder -> storage.reaches(folder, false))
                && access.write().stream().allMatch(folder -> storage.reaches(folder, true));
    }

    /** The skills the agent follows that this workspace can use, as each is saved now. */
    private List<FollowedSkill> followedSkills(AgentDefinition definition) {
        return definition.skills().stream().map(skills::followed).flatMap(Optional::stream).toList();
    }

    AgentView view(Agent agent) {
        List<FollowedSkill> followed = followedSkills(agent.definition());
        return new AgentView(agent.id(), agent.status(), agent.revision(), agent.definition(),
                problems(agent.definition(), followed), followed, agent.createdAt(), agent.updatedAt());
    }

    static InvalidAgent nameTaken(String name) {
        return new InvalidAgent("name-taken", "An agent named \"" + name + "\" already exists in this workspace.");
    }

    private static Conflict changed() {
        return new Conflict("agent.changed",
                "This agent was changed in another tab or window. Reload to see the latest version.");
    }
}
