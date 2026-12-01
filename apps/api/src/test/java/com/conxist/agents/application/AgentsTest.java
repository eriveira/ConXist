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
import com.conxist.agents.domain.AgentVersion;
import com.conxist.agents.domain.McpToolPick;
import com.conxist.agents.domain.SkillDefinition;
import com.conxist.agents.domain.SkillPin;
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
    private final SaveSkillDraft saveSkill = new SaveSkillDraft(skills);
    private final PublishSkill publishSkill = new PublishSkill(skills);
    private final CreateAgent create = new CreateAgent(book);
    private final ListAgents list = new ListAgents(book);
    private final ReadAgent read = new ReadAgent(book);
    private final SaveAgentDraft save = new SaveAgentDraft(book);
    private final PublishAgent publish = new PublishAgent(book);
    private final RestoreAgentVersion restore = new RestoreAgentVersion(book);
    private final ArchiveAgent archive = new ArchiveAgent(book);
    private final List<AgentUse> agentUses = new ArrayList<>();
    private final DeleteAgent deleteAgent = new DeleteAgent(book, (workspaceId, agentId) -> List.copyOf(agentUses));
    private final DeleteSkill deleteSkill = new DeleteSkill(skills, book);

    @Test
    void an_agent_starts_empty_on_the_workspace_default_and_needs_instructions_to_publish() {
        AgentView created = create.create(" Requirements analyst ");

        assertThat(created.draft().name()).isEqualTo("Requirements analyst");
        assertThat(created.draft().purpose()).isEmpty();
        assertThat(created.draft().instructions()).isEmpty();
        assertThat(created.draft().tools()).isEmpty();
        assertThat(created.draft().model())
                .isEqualTo(new AgentModel("anthropic", "default-model", AgentModel.Effort.HIGH));
        assertThat(created.problems()).containsExactly("instructions-required");
        assertThat(created.versions()).isEmpty();
        assertThat(list.list()).singleElement().satisfies(summary -> {
            assertThat(summary.name()).isEqualTo("Requirements analyst");
            assertThat(summary.publishedVersion()).isZero();
        });
        assertCode(() -> publish.publish(created.id(), created.revision()), "agent.not-ready");
    }

    @Test
    void an_agent_without_a_model_or_on_a_model_that_cannot_run_is_not_published() {
        AgentView created = ready("Summarizer");
        AgentDefinition d = created.draft();

        AgentView none = save.save(created.id(), created.revision(), withModel(d, null));
        assertThat(none.problems()).containsExactly("model-required");

        AgentView retired = save.save(created.id(), none.revision(),
                withModel(d, new AgentModel("anthropic", "claude-retired", AgentModel.Effort.LOW)));
        assertThat(retired.problems()).containsExactly("model-unavailable");
        assertCode(() -> publish.publish(created.id(), retired.revision()), "agent.model-unavailable");

        AgentView back = save.save(created.id(), retired.revision(), withModel(d, SONNET));
        assertThat(back.problems()).isEmpty();
        models.connected = false;
        assertThat(read.get(created.id()).problems()).containsExactly("model-unavailable");
    }

    @Test
    void names_are_unique_in_a_workspace_ignoring_case() {
        AgentView first = create.create("Triage");
        AgentView second = create.create("Other");

        assertCode(() -> create.create("TRIAGE"), "agent.name-taken");
        assertCode(() -> save.save(second.id(), second.revision(), renamed(second.draft(), "triage")),
                "agent.name-taken");
        workspace = new FixedWorkspace(UUID.randomUUID());
        assertThat(create.create("Triage").id()).isNotEqualTo(first.id());
    }

    @Test
    void edits_go_to_the_draft_and_publishing_makes_numbered_versions() {
        AgentView created = ready("Summarizer");
        AgentView v1 = publish.publish(created.id(), created.revision());
        clock.advance(Duration.ofMinutes(1));
        AgentView edited = save.save(v1.id(), v1.revision(), renamed(v1.draft(), "Weekly summary"));

        assertThat(v1.publishedVersion()).isEqualTo(1);
        assertThat(v1.draftPublished()).isTrue();
        assertThat(edited.draftPublished()).isFalse();
        assertThat(edited.publishedVersion()).isEqualTo(1);
        assertThat(read.version(created.id(), 1).definition().name()).isEqualTo("Summarizer");

        AgentView v2 = publish.publish(edited.id(), edited.revision());
        assertThat(v2.versions()).extracting(AgentView.VersionInfo::number).containsExactly(2, 1);
        assertThat(read.version(created.id(), 2).definition().name()).isEqualTo("Weekly summary");
    }

    @Test
    void a_stale_editor_cannot_overwrite_a_newer_draft() {
        AgentView created = ready("Summarizer");
        save.save(created.id(), created.revision(), renamed(created.draft(), "From tab one"));

        assertThatThrownBy(() -> save.save(created.id(), created.revision(), renamed(created.draft(), "Tab two")))
                .isInstanceOf(Conflict.class).hasMessageContaining("another tab");
        assertThat(read.get(created.id()).draft().name()).isEqualTo("From tab one");
    }

    @Test
    void saving_an_unchanged_draft_keeps_its_revision() {
        AgentView created = ready("Summarizer");

        assertThat(save.save(created.id(), created.revision(), created.draft()).revision())
                .isEqualTo(created.revision());
    }

    @Test
    void restoring_copies_a_version_into_the_draft() {
        AgentView created = ready("Summarizer");
        AgentView v1 = publish.publish(created.id(), created.revision());
        AgentView edited = save.save(v1.id(), v1.revision(), renamed(v1.draft(), "Changed"));
        AgentView v2 = publish.publish(edited.id(), edited.revision());

        AgentView restored = restore.restore(v2.id(), 1, v2.revision());

        assertThat(restored.draft().name()).isEqualTo("Summarizer");
        assertThat(restored.publishedVersion()).isEqualTo(2);
        assertThat(restored.draftPublished()).isFalse();
        assertCode(() -> restore.restore(v2.id(), 9, restored.revision()), "agent.version-not-found");
    }

    @Test
    void an_agent_follows_a_skill_at_the_version_it_is_pinned_to() {
        SkillView skill = addSkill.create("Acme style");
        SkillView drafted = saveSkill.save(skill.id(), skill.revision(), new SkillDefinition("Acme style",
                "When writing for customers.", "Say customer, never user.", List.of()));
        SkillView v1 = publishSkill.publish(drafted.id(), drafted.revision(), "First version");
        AgentView created = ready("Summarizer");

        AgentView following = save.save(created.id(), created.revision(),
                withSkills(created.draft(), List.of(new SkillPin(skill.id(), 1))));
        SkillView edited = saveSkill.save(v1.id(), v1.revision(), new SkillDefinition("Acme style",
                "When writing for customers.", "Say customer. Short sentences.", List.of()));
        publishSkill.publish(edited.id(), edited.revision(), "");

        assertThat(read.get(following.id()).skills()).singleElement().satisfies(pinned -> {
            assertThat(pinned.version()).isEqualTo(1);
            assertThat(pinned.newestVersion()).isEqualTo(2);
            assertThat(pinned.source()).isEqualTo(SkillSource.YOURS);
        });
        assertThat(list.list()).singleElement().extracting(AgentSummary::skills)
                .isEqualTo(List.of(new SkillPin(skill.id(), 1)));
        assertThat(publish.publish(following.id(), following.revision()).publishedVersion()).isEqualTo(1);
    }

    @Test
    void a_skill_that_needs_a_tool_the_agent_lacks_blocks_publishing() {
        AgentView created = create.create("Writer");
        AgentView ready = save.save(created.id(), created.revision(), withSkills(
                new AgentDefinition("Writer", "", "Write.", List.of(), List.of(), SONNET, List.of()),
                List.of(new SkillPin(summarySkill().id(), 1))));

        assertThat(ready.problems()).containsExactly("skill-needs-tool");
        assertThat(ready.skills()).singleElement().extracting(PinnedSkill::name).isEqualTo("Meeting summary");
        assertCode(() -> publish.publish(ready.id(), ready.revision()), "agent.skill-needs-tool");
    }

    @Test
    void a_pin_to_a_skill_this_workspace_cannot_use_is_missing() {
        SkillView other = addSkill.create("Elsewhere");
        SkillView drafted = saveSkill.save(other.id(), other.revision(),
                new SkillDefinition("Elsewhere", "When in another workspace.", "Do it.", List.of()));
        publishSkill.publish(drafted.id(), drafted.revision(), "");
        workspace = new FixedWorkspace(UUID.randomUUID());
        AgentView created = ready("Summarizer");

        AgentView pinned = save.save(created.id(), created.revision(), withSkills(created.draft(), List.of(
                new SkillPin(other.id(), 1), new SkillPin(UUID.randomUUID(), 9))));

        assertThat(pinned.skills()).isEmpty();
        assertThat(pinned.problems()).containsExactly("skill-missing");
        assertCode(() -> publish.publish(pinned.id(), pinned.revision()), "agent.skill-missing");
    }

    @Test
    void the_agents_on_a_model_are_the_active_ones_whose_draft_picks_it_by_name() {
        ReadAgentBriefs briefs = new ReadAgentBriefs(book, skills);
        ready("zed");
        ready("Alpha");
        AgentView gone = ready("Gone");
        archive.archive(gone.id(), gone.revision());
        AgentView none = ready("None");
        save.save(none.id(), none.revision(), withModel(none.draft(), null));
        AgentView haiku = ready("Haiku one");
        save.save(haiku.id(), haiku.revision(),
                withModel(haiku.draft(), new AgentModel("anthropic", "claude-haiku-5-5", AgentModel.Effort.LOW)));

        assertThat(briefs.usingModel("anthropic", "claude-sonnet-5-5")).containsExactly("Alpha", "zed");
        assertThat(briefs.usingModel("openai", "claude-sonnet-5-5")).isEmpty();
        assertThat(briefs.usingModel("anthropic", "claude-haiku-5-5")).containsExactly("Haiku one");
    }

    @Test
    void other_modules_list_the_agents_by_name_with_their_newest_version_and_whether_archived() {
        AgentView zeta = ready("zeta");
        AgentView alphaDraft = ready("Alpha");
        AgentView alpha = publish.publish(alphaDraft.id(), alphaDraft.revision());
        AgentView beta = ready("beta");
        archive.archive(beta.id(), beta.revision());

        assertThat(new ListAgentCards(book).all()).containsExactly(
                new com.conxist.agents.AgentCards.AgentCard(alpha.id(), "Alpha", 1, false),
                new com.conxist.agents.AgentCards.AgentCard(beta.id(), "beta", 0, true),
                new com.conxist.agents.AgentCards.AgentCard(zeta.id(), "zeta", 0, false));
    }

    @Test
    void archived_agents_stay_listed_and_can_come_back() {
        AgentView created = ready("Summarizer");
        AgentView archived = archive.archive(created.id(), created.revision());

        assertThat(list.list()).singleElement().extracting(AgentSummary::status).isEqualTo(AgentStatus.ARCHIVED);
        assertCode(() -> publish.publish(archived.id(), archived.revision()), "agent.archived");
        assertThat(archive.unarchive(archived.id(), archived.revision()).status()).isEqualTo(AgentStatus.ACTIVE);
    }

    @Test
    void an_agent_is_deleted_with_its_versions_unless_something_uses_it_or_it_changed() {
        AgentView created = ready("Summarizer");
        AgentView published = publish.publish(created.id(), created.revision());

        assertCode(() -> deleteAgent.delete(published.id(), created.revision()), "agent.changed");
        agentUses.add(new AgentUse("FLOW", UUID.randomUUID(), "Triage", "LIVE", false));
        assertThat(deleteAgent.uses(published.id())).hasSize(1);
        assertCode(() -> deleteAgent.delete(published.id(), published.revision()), "agent.in-use");
        agentUses.clear();

        deleteAgent.delete(published.id(), published.revision());

        assertThat(list.list()).isEmpty();
        assertThatThrownBy(() -> read.get(published.id())).isInstanceOf(NotFound.class);
        assertThat(repository.versions).isEmpty();
    }

    @Test
    void a_skill_an_agent_follows_in_its_draft_or_live_version_is_not_deleted() {
        SkillView skill = addSkill.create("Acme style");
        SkillView drafted = saveSkill.save(skill.id(), skill.revision(), new SkillDefinition("Acme style",
                "When writing for customers.", "Say customer, never user.", List.of()));
        SkillView v1 = publishSkill.publish(drafted.id(), drafted.revision(), "");
        AgentView created = ready("Summarizer");
        AgentView following = save.save(created.id(), created.revision(),
                withSkills(created.draft(), List.of(new SkillPin(skill.id(), 1))));
        AgentView live = publish.publish(following.id(), following.revision());

        assertThat(deleteSkill.uses(skill.id())).singleElement().satisfies(use -> {
            assertThat(use.name()).isEqualTo("Summarizer");
            assertThat(use.where()).isEqualTo("BOTH");
        });
        assertCode(() -> deleteSkill.delete(skill.id(), v1.revision()), "skill.in-use");

        // Out of the draft but still in the live version: still in use, and an archived agent still counts.
        AgentView dropped = save.save(live.id(), live.revision(), withSkills(live.draft(), List.of()));
        AgentView archived = archive.archive(dropped.id(), dropped.revision());
        assertThat(deleteSkill.uses(skill.id())).singleElement().satisfies(use -> {
            assertThat(use.where()).isEqualTo("LIVE");
            assertThat(use.archived()).isTrue();
        });

        AgentView back = archive.unarchive(archived.id(), archived.revision());
        publish.publish(back.id(), back.revision());
        assertThat(deleteSkill.uses(skill.id())).isEmpty();
        deleteSkill.delete(skill.id(), v1.revision());
        assertThatThrownBy(() -> deleteSkill.uses(skill.id())).isInstanceOf(NotFound.class);
    }

    @Test
    void an_mcp_tool_the_workspace_no_longer_allows_blocks_publishing_and_uses_name_draft_and_live() {
        UUID server = UUID.randomUUID();
        allowedMcpTools.add(server + "/search_docs");
        allowedMcpTools.add(server + "/get_doc");
        ReadAgentBriefs briefs = new ReadAgentBriefs(book, skills);
        AgentView created = ready("Researcher");
        AgentView using = save.save(created.id(), created.revision(), withMcpTools(created.draft(),
                List.of(new McpToolPick(server, "search_docs"))));
        AgentView live = publish.publish(using.id(), using.revision());
        AgentView moved = save.save(live.id(), live.revision(), withMcpTools(live.draft(),
                List.of(new McpToolPick(server, "get_doc"))));

        assertThat(briefs.mcpToolUses()).extracting(AgentBriefs.McpToolUse::tool, AgentBriefs.McpToolUse::where)
                .containsExactlyInAnyOrder(tuple("get_doc", "DRAFT"), tuple("search_docs", "LIVE"));
        assertThat(briefs.draft(moved.id()).orElseThrow().mcpTools())
                .containsExactly(new AgentBrief.McpTool(server, "get_doc"));

        allowedMcpTools.remove(server + "/get_doc");
        AgentView blocked = read.get(moved.id());
        assertThat(blocked.problems()).containsExactly("mcp-tool-unavailable");
        assertCode(() -> publish.publish(blocked.id(), blocked.revision()), "agent.mcp-tool-unavailable");
    }

    @Test
    void conxist_tool_uses_name_draft_live_and_archived_agents() {
        ListToolUses toolUses = new ListToolUses(book);
        AgentView created = ready("Notes");
        AgentDefinition d = created.draft();
        AgentView withMeetings = save.save(created.id(), created.revision(), new AgentDefinition(d.name(), d.purpose(),
                d.instructions(), d.skills(), List.of(AgentTool.GET_TRANSCRIPT, AgentTool.LIST_MEETINGS), d.model(),
                d.mcpTools()));
        AgentView live = publish.publish(withMeetings.id(), withMeetings.revision());
        save.save(live.id(), live.revision(), new AgentDefinition(d.name(), d.purpose(), d.instructions(), d.skills(),
                List.of(AgentTool.GET_TRANSCRIPT, AgentTool.LIST_SOURCES), d.model(), d.mcpTools()));
        AgentView other = ready("Digest");
        AgentView moved = save.save(other.id(), other.revision(), new AgentDefinition(other.draft().name(),
                other.draft().purpose(), other.draft().instructions(), other.draft().skills(),
                List.of(AgentTool.LIST_MEETINGS), other.draft().model(), other.draft().mcpTools()));
        archive.archive(moved.id(), moved.revision());
        create.create("Empty");

        assertThat(toolUses.list()).extracting(ListToolUses.ToolUse::tool, ListToolUses.ToolUse::agentName,
                ListToolUses.ToolUse::where, ListToolUses.ToolUse::archived)
                .containsExactlyInAnyOrder(
                        tuple(AgentTool.GET_TRANSCRIPT, "Notes", ListToolUses.Where.BOTH, false),
                        tuple(AgentTool.LIST_SOURCES, "Notes", ListToolUses.Where.DRAFT, false),
                        tuple(AgentTool.LIST_MEETINGS, "Notes", ListToolUses.Where.LIVE, false),
                        tuple(AgentTool.LIST_MEETINGS, "Digest", ListToolUses.Where.DRAFT, true));

        workspace = new FixedWorkspace(UUID.randomUUID());
        assertThat(toolUses.list()).isEmpty();
    }

    @Test
    void a_conxist_tool_switches_off_for_agents_only_once_no_agent_uses_it_and_tuga_follows_its_own_switch() {
        SwitchConxistTools tools = new SwitchConxistTools(book, switches, new ListToolUses(book));
        assertThat(tools.view()).allSatisfy(view -> assertThat(view.agents() && view.tuga()).isTrue());
        assertThat(tools.forTuga()).containsExactly("conxist.list_sources", "conxist.list_meetings",
                "conxist.get_transcript");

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
        assertThat(tools.forTuga()).containsExactly("conxist.list_meetings", "conxist.get_transcript");

        AgentDefinition d = notes.draft();
        AgentView picked = save.save(notes.id(), notes.revision(), new AgentDefinition(d.name(), d.purpose(),
                d.instructions(), d.skills(), List.of(AgentTool.GET_TRANSCRIPT, AgentTool.LIST_SOURCES), d.model(),
                d.mcpTools()));
        assertThat(picked.problems()).containsExactly("conxist-tool-unavailable");
        assertCode(() -> publish.publish(picked.id(), picked.revision()), "agent.conxist-tool-unavailable");

        workspace = new FixedWorkspace(UUID.randomUUID());
        assertThat(tools.forTuga()).hasSize(3);
    }

    @Test
    void a_skill_that_needs_a_tool_switched_off_for_agents_says_so_and_the_tool_can_be_switched_on_again() {
        SwitchConxistTools tools = new SwitchConxistTools(book, switches, new ListToolUses(book));
        SkillView skill = summarySkill();
        tools.set(AgentTool.GET_TRANSCRIPT, new ToolSwitch(false, true));
        AgentView created = create.create("Writer");
        AgentView ready = save.save(created.id(), created.revision(), withSkills(
                new AgentDefinition("Writer", "", "Write.", List.of(), List.of(), SONNET, List.of()),
                List.of(new SkillPin(skill.id(), 1))));

        assertThat(ready.problems()).containsExactlyInAnyOrder("conxist-tool-unavailable", "skill-needs-tool");

        tools.set(AgentTool.GET_TRANSCRIPT, new ToolSwitch(true, true));
        assertThat(read.get(ready.id()).problems()).containsExactly("skill-needs-tool");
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

    /** An agent with a name, instructions and the transcript tool: ready to publish. */
    private AgentView ready(String name) {
        AgentView created = create.create(name);
        AgentDefinition d = created.draft();
        return save.save(created.id(), created.revision(), new AgentDefinition(d.name(), "Summarizes a meeting.",
                "Summarize the meeting.", d.skills(), List.of(AgentTool.GET_TRANSCRIPT), SONNET, List.of()));
    }

    /** A published skill that needs the transcript tool. */
    private SkillView summarySkill() {
        SkillView added = addSkill.create("Meeting summary");
        SkillView drafted = saveSkill.save(added.id(), added.revision(), new SkillDefinition("Meeting summary",
                "When summarizing a meeting.", "Keep it short.", List.of(AgentTool.GET_TRANSCRIPT)));
        return publishSkill.publish(drafted.id(), drafted.revision(), "");
    }

    private static AgentDefinition renamed(AgentDefinition d, String name) {
        return new AgentDefinition(name, d.purpose(), d.instructions(), d.skills(), d.tools(), d.model(), d.mcpTools());
    }

    private static AgentDefinition withModel(AgentDefinition d, AgentModel model) {
        return new AgentDefinition(d.name(), d.purpose(), d.instructions(), d.skills(), d.tools(), model, d.mcpTools());
    }

    private static AgentDefinition withSkills(AgentDefinition d, List<SkillPin> skills) {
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
        private final List<AgentVersion> versions = new ArrayList<>();

        @Override
        public boolean insertIfNameFree(Agent agent) {
            if (nameTaken(agent.workspaceId(), agent.draft().name(), agent.id())) {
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
            versions.removeIf(version -> version.agentId().equals(agentId));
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
                    && !a.id().equals(except) && a.draft().name().equalsIgnoreCase(name));
        }

        @Override
        public void addVersion(AgentVersion version) {
            versions.add(version);
        }

        @Override
        public List<AgentView.VersionInfo> versionInfos(UUID workspaceId, UUID agentId) {
            return versions.stream().filter(v -> v.agentId().equals(agentId) && find(workspaceId, agentId).isPresent())
                    .sorted(Comparator.comparingInt(AgentVersion::number).reversed())
                    .map(v -> new AgentView.VersionInfo(v.number(), v.publishedAt())).toList();
        }

        @Override
        public Optional<AgentVersion> version(UUID workspaceId, UUID agentId, int number) {
            return versions.stream().filter(v -> v.agentId().equals(agentId) && v.number() == number
                    && find(workspaceId, agentId).isPresent()).findFirst();
        }
    }
}
