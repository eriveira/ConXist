package com.conxist.agents.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.agents.domain.Agent;
import com.conxist.agents.AgentBrief;
import com.conxist.agents.AgentBriefs;
import com.conxist.agents.AgentModels;
import com.conxist.agents.domain.AgentDefinition;
import com.conxist.agents.domain.AgentModel;
import com.conxist.agents.domain.AgentStatus;
import com.conxist.agents.domain.AgentTool;
import com.conxist.agents.domain.McpToolPick;
import com.conxist.agents.domain.SkillDefinition;
import com.conxist.agents.domain.SkillSource;
import com.conxist.agents.domain.ToolSwitch;
import com.conxist.platform.Conflict;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.testing.FixedWorkspace;
import com.conxist.testing.ImmediateUnitOfWork;
import com.conxist.testing.TestClock;
import org.junit.jupiter.api.Test;

class AgentsTest {

    private final InMemoryAgents repository = new InMemoryAgents();
    private final TestClock.Moving clock = TestClock.moving();
    private FixedWorkspace workspace = FixedWorkspace.standard();
    private final SkillBook skills = new SkillBook(new InMemorySkills(), () -> workspace.id(),
            new ImmediateUnitOfWork(), clock);
    private final Models models = new Models();
    private final java.util.Set<String> allowedMcpTools = new java.util.HashSet<>();
    private final Map<UUID, Map<AgentTool, ToolSwitch>> savedSwitches = new HashMap<>();
    private final ToolSwitchesRepository switches = new ToolSwitchesRepository() {
        @Override
        public Map<AgentTool, ToolSwitch> find(UUID workspaceId) {
            return Map.copyOf(savedSwitches.getOrDefault(workspaceId, Map.of()));
        }

        @Override
        public void save(UUID workspaceId, AgentTool tool, ToolSwitch value, Instant at) {
            savedSwitches.computeIfAbsent(workspaceId, id -> new HashMap<>()).put(tool, value);
        }
    };
    private final AgentBook book = new AgentBook(repository, () -> workspace.id(),
            skills, models,
            (serverId, tool) -> allowedMcpTools.contains(serverId + "/" + tool), com.conxist.agents.AgentStorage.none(),
            switches, new ImmediateUnitOfWork(), clock);
    private final AddSkill addSkill = new AddSkill(skills);
    private final SaveSkill saveSkill = new SaveSkill(skills);
    private final CreateAgent create = new CreateAgent(book);
    private final ListAgents list = new ListAgents(book);
    private final ReadAgent read = new ReadAgent(book);
    private final SaveAgent save = new SaveAgent(book);
    private final ArchiveAgent archive = new ArchiveAgent(book);
    private final List<AgentUse> agentUses = new ArrayList<>();
    private final DeleteAgent deleteAgent = new DeleteAgent(book, (workspaceId, agentId) -> List.copyOf(agentUses));
    private final DeleteSkill deleteSkill = new DeleteSkill(skills, book);

    @Test
    void an_agent_starts_empty_on_the_workspace_default_and_needs_instructions_to_run() {
        AgentView created = create.create(" Requirements analyst ");

        assertThat(created.definition().name()).isEqualTo("Requirements analyst");
        assertThat(created.definition().purpose()).isEmpty();
        assertThat(created.definition().instructions()).isEmpty();
        assertThat(created.definition().tools()).isEmpty();
        assertThat(created.definition().model())
                .isEqualTo(new AgentModel("anthropic", "default-model", AgentModel.Effort.HIGH));
        assertThat(created.problems()).containsExactly("instructions-required");
        assertThat(list.list()).singleElement().satisfies(summary -> {
            assertThat(summary.name()).isEqualTo("Requirements analyst");
            assertThat(summary.ready()).isFalse();
        });
    }

    @Test
    void an_agent_without_a_model_or_on_a_model_that_cannot_run_is_not_ready() {
        AgentView created = ready("Summarizer");
        AgentDefinition d = created.definition();

        AgentView none = save.save(created.id(), created.revision(), withModel(d, null));
        assertThat(none.problems()).containsExactly("model-required");

        AgentView retired = save.save(created.id(), none.revision(),
                withModel(d, new AgentModel("anthropic", "claude-retired", AgentModel.Effort.LOW)));
        assertThat(retired.problems()).containsExactly("model-unavailable");

        AgentView back = save.save(created.id(), retired.revision(), withModel(d, SONNET));
        assertThat(back.problems()).isEmpty();
        assertThat(list.list()).singleElement().extracting(AgentSummary::ready).isEqualTo(true);
        models.connected = false;
        assertThat(read.get(created.id()).problems()).containsExactly("model-unavailable");
    }

    @Test
    void names_are_unique_in_a_workspace_ignoring_case() {
        AgentView first = create.create("Triage");
        AgentView second = create.create("Other");

        assertCode(() -> create.create("TRIAGE"), "agent.name-taken");
        assertCode(() -> save.save(second.id(), second.revision(), renamed(second.definition(), "triage")),
                "agent.name-taken");
        workspace = new FixedWorkspace(UUID.randomUUID());
        assertThat(create.create("Triage").id()).isNotEqualTo(first.id());
    }

    @Test
    void what_is_saved_is_what_runs() {
        ReadAgentBriefs briefs = new ReadAgentBriefs(book, skills);
        AgentView created = ready("Summarizer");
        clock.advance(Duration.ofMinutes(1));
        AgentView edited = save.save(created.id(), created.revision(), renamed(created.definition(), "Weekly"));

        assertThat(edited.definition().name()).isEqualTo("Weekly");
        assertThat(briefs.find(created.id()).orElseThrow().name()).isEqualTo("Weekly");
    }

    @Test
    void a_stale_editor_cannot_overwrite_a_newer_save() {
        AgentView created = ready("Summarizer");
        save.save(created.id(), created.revision(), renamed(created.definition(), "From tab one"));

        assertThatThrownBy(() -> save.save(created.id(), created.revision(), renamed(created.definition(), "Tab two")))
                .isInstanceOf(Conflict.class).hasMessageContaining("another tab");
        assertThat(read.get(created.id()).definition().name()).isEqualTo("From tab one");
    }

    @Test
    void saving_an_unchanged_agent_keeps_its_revision() {
        AgentView created = ready("Summarizer");

        assertThat(save.save(created.id(), created.revision(), created.definition()).revision())
                .isEqualTo(created.revision());
    }

    @Test
    void an_agent_follows_a_skill_as_it_is_saved_now() {
        ReadAgentBriefs briefs = new ReadAgentBriefs(book, skills);
        SkillView skill = addSkill.create("Acme style");
        SkillView drafted = saveSkill.save(skill.id(), skill.revision(), new SkillDefinition("Acme style",
                "When writing for customers.", "Say customer, never user."));
        AgentView created = ready("Summarizer");

        AgentView following = save.save(created.id(), created.revision(),
                withSkills(created.definition(), List.of(skill.id())));
        saveSkill.save(drafted.id(), drafted.revision(), new SkillDefinition("Acme style",
                "When writing for customers.", "Say customer. Short sentences."));

        assertThat(read.get(following.id()).skills()).singleElement().satisfies(followed -> {
            assertThat(followed.name()).isEqualTo("Acme style");
            assertThat(followed.source()).isEqualTo(SkillSource.YOURS);
            assertThat(followed.ready()).isTrue();
        });
        assertThat(briefs.find(following.id()).orElseThrow().skills()).singleElement()
                .extracting(AgentBrief.Skill::instructions).isEqualTo("Say customer. Short sentences.");
        assertThat(list.list()).singleElement().extracting(AgentSummary::skills).isEqualTo(List.of(skill.id()));
        assertThat(read.get(following.id()).problems()).isEmpty();
    }

    @Test
    void a_skill_without_instructions_keeps_an_agent_that_follows_it_from_running() {
        SkillView empty = addSkill.create("Empty");
        AgentView created = ready("Writer");

        AgentView following = save.save(created.id(), created.revision(),
                withSkills(created.definition(), List.of(empty.id())));

        assertThat(following.skills()).singleElement().extracting(FollowedSkill::ready).isEqualTo(false);
        assertThat(following.problems()).containsExactly("skill-not-ready");
    }

    @Test
    void a_skill_this_workspace_cannot_use_is_missing() {
        SkillView other = summarySkill();
        workspace = new FixedWorkspace(UUID.randomUUID());
        AgentView created = ready("Summarizer");

        AgentView following = save.save(created.id(), created.revision(), withSkills(created.definition(),
                List.of(other.id(), UUID.randomUUID())));

        assertThat(following.skills()).isEmpty();
        assertThat(following.problems()).containsExactly("skill-missing");
    }

    @Test
    void the_agents_on_a_model_are_the_active_ones_that_pick_it_by_name() {
        ReadAgentBriefs briefs = new ReadAgentBriefs(book, skills);
        ready("zed");
        ready("Alpha");
        AgentView gone = ready("Gone");
        archive.archive(gone.id(), gone.revision());
        AgentView none = ready("None");
        save.save(none.id(), none.revision(), withModel(none.definition(), null));
        AgentView haiku = ready("Haiku one");
        save.save(haiku.id(), haiku.revision(),
                withModel(haiku.definition(), new AgentModel("anthropic", "claude-haiku-5-5", AgentModel.Effort.LOW)));

        assertThat(briefs.usingModel("anthropic", "claude-sonnet-5-5")).containsExactly("Alpha", "zed");
        assertThat(briefs.usingModel("openai", "claude-sonnet-5-5")).isEmpty();
        assertThat(briefs.usingModel("anthropic", "claude-haiku-5-5")).containsExactly("Haiku one");
    }

    @Test
    void other_modules_list_the_agents_by_name_with_whether_each_is_ready_and_archived() {
        AgentView zeta = create.create("zeta");
        AgentView alpha = ready("Alpha");
        AgentView beta = ready("beta");
        archive.archive(beta.id(), beta.revision());

        assertThat(new ListAgentCards(book).all()).containsExactly(
                new com.conxist.agents.AgentCards.AgentCard(alpha.id(), "Alpha", true, false),
                new com.conxist.agents.AgentCards.AgentCard(beta.id(), "beta", true, true),
                new com.conxist.agents.AgentCards.AgentCard(zeta.id(), "zeta", false, false));
    }

    @Test
    void archived_agents_stay_listed_and_can_come_back() {
        AgentView created = ready("Summarizer");
        AgentView archived = archive.archive(created.id(), created.revision());

        assertThat(list.list()).singleElement().extracting(AgentSummary::status).isEqualTo(AgentStatus.ARCHIVED);
        assertCode(() -> save.save(archived.id(), archived.revision(), renamed(archived.definition(), "Other")),
                "agent.archived");
        assertThat(archive.unarchive(archived.id(), archived.revision()).status()).isEqualTo(AgentStatus.ACTIVE);
    }

    @Test
    void an_agent_is_deleted_unless_something_uses_it_or_it_changed() {
        AgentView created = ready("Summarizer");
        AgentView changed = save.save(created.id(), created.revision(), renamed(created.definition(), "Changed"));

        assertCode(() -> deleteAgent.delete(changed.id(), created.revision()), "agent.changed");
        agentUses.add(new AgentUse("FLOW", UUID.randomUUID(), "Triage", false));
        assertThat(deleteAgent.uses(changed.id())).hasSize(1);
        assertCode(() -> deleteAgent.delete(changed.id(), changed.revision()), "agent.in-use");
        agentUses.clear();

        deleteAgent.delete(changed.id(), changed.revision());

        assertThat(list.list()).isEmpty();
        assertThatThrownBy(() -> read.get(changed.id())).isInstanceOf(NotFound.class);
    }

    @Test
    void a_skill_an_agent_follows_is_not_deleted_even_when_the_agent_is_archived() {
        SkillView skill = summarySkill();
        AgentView created = ready("Summarizer");
        AgentView following = save.save(created.id(), created.revision(),
                withSkills(created.definition(), List.of(skill.id())));

        assertThat(deleteSkill.uses(skill.id())).singleElement().satisfies(use -> {
            assertThat(use.name()).isEqualTo("Summarizer");
            assertThat(use.archived()).isFalse();
        });
        assertCode(() -> deleteSkill.delete(skill.id(), skill.revision()), "skill.in-use");

        AgentView archived = archive.archive(following.id(), following.revision());
        assertThat(deleteSkill.uses(skill.id())).singleElement().extracting(AgentUse::archived).isEqualTo(true);

        AgentView back = archive.unarchive(archived.id(), archived.revision());
        save.save(back.id(), back.revision(), withSkills(back.definition(), List.of()));
        assertThat(deleteSkill.uses(skill.id())).isEmpty();
        deleteSkill.delete(skill.id(), skill.revision());
        assertThatThrownBy(() -> deleteSkill.uses(skill.id())).isInstanceOf(NotFound.class);
    }

    @Test
    void an_mcp_tool_the_workspace_no_longer_allows_is_a_problem_and_uses_name_the_agent() {
        UUID server = UUID.randomUUID();
        allowedMcpTools.add(server + "/search_docs");
        allowedMcpTools.add(server + "/get_doc");
        ReadAgentBriefs briefs = new ReadAgentBriefs(book, skills);
        AgentView created = ready("Researcher");
        AgentView using = save.save(created.id(), created.revision(), withMcpTools(created.definition(),
                List.of(new McpToolPick(server, "get_doc"))));

        assertThat(briefs.mcpToolUses()).extracting(AgentBriefs.McpToolUse::tool, AgentBriefs.McpToolUse::agentName)
                .containsExactly(tuple("get_doc", "Researcher"));
        assertThat(briefs.find(using.id()).orElseThrow().mcpTools())
                .containsExactly(new AgentBrief.McpTool(server, "get_doc"));

        allowedMcpTools.remove(server + "/get_doc");
        assertThat(read.get(using.id()).problems()).containsExactly("mcp-tool-unavailable");
    }

    @Test
    void conxist_tool_uses_name_active_and_archived_agents() {
        ListToolUses toolUses = new ListToolUses(book);
        AgentView created = ready("Notes");
        AgentDefinition d = created.definition();
        save.save(created.id(), created.revision(), new AgentDefinition(d.name(), d.purpose(), d.instructions(),
                d.skills(), List.of(AgentTool.GET_TRANSCRIPT, AgentTool.LIST_SOURCES), d.model(), d.mcpTools()));
        AgentView other = ready("Digest");
        AgentDefinition o = other.definition();
        AgentView moved = save.save(other.id(), other.revision(), new AgentDefinition(o.name(), o.purpose(),
                o.instructions(), o.skills(), List.of(AgentTool.LIST_MEETINGS), o.model(), o.mcpTools()));
        archive.archive(moved.id(), moved.revision());
        create.create("Empty");

        assertThat(toolUses.list()).extracting(ListToolUses.ToolUse::tool, ListToolUses.ToolUse::agentName,
                ListToolUses.ToolUse::archived)
                .containsExactlyInAnyOrder(
                        tuple(AgentTool.GET_TRANSCRIPT, "Notes", false),
                        tuple(AgentTool.LIST_SOURCES, "Notes", false),
                        tuple(AgentTool.LIST_MEETINGS, "Digest", true));

        workspace = new FixedWorkspace(UUID.randomUUID());
        assertThat(toolUses.list()).isEmpty();
    }

    @Test
    void a_conxist_tool_switches_off_for_agents_only_once_no_agent_uses_it_and_tuga_follows_its_own_switch() {
        SwitchConxistTools tools = new SwitchConxistTools(book, switches, new ListToolUses(book));
        assertThat(tools.view()).allSatisfy(view -> assertThat(view.agents() && view.tuga()).isTrue());
        assertThat(tools.forTuga()).containsExactly("conxist.list_sources", "conxist.list_meetings",
                "conxist.get_transcript", "conxist.search_knowledge");

        AgentView notes = ready("Notes");
        assertThatThrownBy(() -> tools.set(AgentTool.GET_TRANSCRIPT, new ToolSwitch(false, true)))
                .isInstanceOf(Conflict.class).hasMessageContaining("Notes uses this tool")
                .extracting(e -> ((Conflict) e).code()).isEqualTo("conxist-tool.in-use");

        tools.set(AgentTool.LIST_SOURCES, new ToolSwitch(false, false));
        assertThat(tools.view()).filteredOn(view -> view.tool() == AgentTool.LIST_SOURCES).singleElement()
                .satisfies(view -> {
                    assertThat(view.agents()).isFalse();
                    assertThat(view.tuga()).isFalse();
                });
        assertThat(tools.forTuga()).containsExactly("conxist.list_meetings", "conxist.get_transcript",
                "conxist.search_knowledge");

        AgentDefinition d = notes.definition();
        AgentView picked = save.save(notes.id(), notes.revision(), new AgentDefinition(d.name(), d.purpose(),
                d.instructions(), d.skills(), List.of(AgentTool.GET_TRANSCRIPT, AgentTool.LIST_SOURCES), d.model(),
                d.mcpTools()));
        assertThat(picked.problems()).containsExactly("conxist-tool-unavailable");

        workspace = new FixedWorkspace(UUID.randomUUID());
        assertThat(tools.forTuga()).hasSize(4);
    }

    @Test
    void a_tool_switched_off_for_agents_says_so_and_the_tool_can_be_switched_on_again() {
        SwitchConxistTools tools = new SwitchConxistTools(book, switches, new ListToolUses(book));
        tools.set(AgentTool.GET_TRANSCRIPT, new ToolSwitch(false, true));
        AgentView created = create.create("Writer");
        AgentView ready = save.save(created.id(), created.revision(), new AgentDefinition("Writer", "", "Write.",
                List.of(summarySkill().id()), List.of(AgentTool.GET_TRANSCRIPT), SONNET, List.of()));

        assertThat(ready.problems()).containsExactly("conxist-tool-unavailable");

        tools.set(AgentTool.GET_TRANSCRIPT, new ToolSwitch(true, true));
        assertThat(read.get(ready.id()).problems()).isEmpty();
        // Already off, the Tuga switch alone changes without the in-use check.
        tools.set(AgentTool.LIST_SOURCES, new ToolSwitch(false, true));
        tools.set(AgentTool.LIST_SOURCES, new ToolSwitch(false, false));
    }

    @Test
    void another_workspaces_agent_is_not_found() {
        AgentView created = ready("Summarizer");
        workspace = new FixedWorkspace(UUID.randomUUID());

        assertThatThrownBy(() -> read.get(created.id())).isInstanceOf(NotFound.class);
        assertThat(list.list()).isEmpty();
    }

    /** An agent with a name, instructions and the transcript tool: ready to run. */
    private AgentView ready(String name) {
        AgentView created = create.create(name);
        AgentDefinition d = created.definition();
        return save.save(created.id(), created.revision(), new AgentDefinition(d.name(), "Summarizes a meeting.",
                "Summarize the meeting.", d.skills(), List.of(AgentTool.GET_TRANSCRIPT), SONNET, List.of()));
    }

    /** A skill agents can follow. */
    private SkillView summarySkill() {
        SkillView added = addSkill.create("Meeting summary");
        return saveSkill.save(added.id(), added.revision(), new SkillDefinition("Meeting summary",
                "When summarizing a meeting.", "Keep it short."));
    }

    private static AgentDefinition renamed(AgentDefinition d, String name) {
        return new AgentDefinition(name, d.purpose(), d.instructions(), d.skills(), d.tools(), d.model(), d.mcpTools());
    }

    private static AgentDefinition withModel(AgentDefinition d, AgentModel model) {
        return new AgentDefinition(d.name(), d.purpose(), d.instructions(), d.skills(), d.tools(), model, d.mcpTools());
    }

    private static AgentDefinition withSkills(AgentDefinition d, List<UUID> skills) {
        return new AgentDefinition(d.name(), d.purpose(), d.instructions(), skills, d.tools(), d.model(), d.mcpTools());
    }

    private static AgentDefinition withMcpTools(AgentDefinition d, List<McpToolPick> tools) {
        return new AgentDefinition(d.name(), d.purpose(), d.instructions(), d.skills(), d.tools(), d.model(), tools);
    }

    private static final AgentModel SONNET = new AgentModel("anthropic", "claude-sonnet-5-5", AgentModel.Effort.MEDIUM);

    /** Anthropic with its three models; a new agent starts on a made-up workspace default. */
    private static final class Models implements AgentModels {
        private boolean connected = true;

        @Override
        public Start start() {
            return new Start("anthropic", "default-model", "HIGH");
        }

        @Override
        public boolean available(String provider, String model) {
            return connected && provider.equals("anthropic") && List.of("claude-haiku-5-5", "claude-sonnet-5-5",
                    "claude-opus-5-5", "default-model").contains(model);
        }
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(RuleViolation.class)
                .extracting(e -> ((RuleViolation) e).code()).isEqualTo(code);
    }

    private static final class InMemoryAgents implements AgentRepository {

        private final Map<UUID, Agent> agents = new HashMap<>();

        @Override
        public boolean insertIfNameFree(Agent agent) {
            if (nameTaken(agent.workspaceId(), agent.definition().name(), agent.id())) {
                return false;
            }
            agents.put(agent.id(), agent);
            return true;
        }

        @Override
        public boolean update(Agent agent, long expectedRevision) {
            Agent current = agents.get(agent.id());
            if (current == null || current.revision() != expectedRevision) {
                return false;
            }
            agents.put(agent.id(), agent);
            return true;
        }

        @Override
        public boolean delete(UUID workspaceId, UUID agentId, long expectedRevision) {
            Agent current = agents.get(agentId);
            if (current == null || !current.workspaceId().equals(workspaceId) || current.revision() != expectedRevision) {
                return false;
            }
            agents.remove(agentId);
            return true;
        }

        @Override
        public Optional<Agent> find(UUID workspaceId, UUID agentId) {
            return Optional.ofNullable(agents.get(agentId)).filter(a -> a.workspaceId().equals(workspaceId));
        }

        @Override
        public List<Agent> findAll(UUID workspaceId) {
            return agents.values().stream().filter(a -> a.workspaceId().equals(workspaceId))
                    .sorted(Comparator.comparing(Agent::updatedAt).reversed()).toList();
        }

        @Override
        public boolean nameTaken(UUID workspaceId, String name, UUID except) {
            return agents.values().stream().anyMatch(a -> a.workspaceId().equals(workspaceId)
                    && !a.id().equals(except) && a.definition().name().equalsIgnoreCase(name));
        }

    }
}
