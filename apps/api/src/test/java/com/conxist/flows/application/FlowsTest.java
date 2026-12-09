package com.conxist.flows.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.agents.AgentCards.AgentCard;
import com.conxist.connectors.PlaudAccess;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.flows.domain.AgentStep;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowProblem;
import com.conxist.flows.domain.FlowVersion;
import com.conxist.flows.domain.Line;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.FlowRuns;
import com.conxist.flows.domain.SourceSettings;
import com.conxist.platform.Conflict;
import com.conxist.sources.Provider;
import com.conxist.sources.SourceCatalog;
import com.conxist.sources.SourceCategory;
import com.conxist.sources.SourceSummary;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.testing.FixedWorkspace;
import com.conxist.testing.ImmediateUnitOfWork;
import com.conxist.testing.TestClock;
import org.junit.jupiter.api.Test;

class FlowsTest {

    private static final UUID SUMMARIZER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID ARCHIVED = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID PLAUD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID UPLOADS = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private static final UUID PLAUD_LIVE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID DRAFT_ONLY = UUID.fromString("00000000-0000-0000-0000-0000000000a3");

    private final InMemoryFlows repository = new InMemoryFlows();
    private final TestClock.Moving clock = TestClock.moving();
    private FixedWorkspace workspace = FixedWorkspace.standard();
    private final List<AgentCard> cards = new ArrayList<>(List.of(
            new AgentCard(SUMMARIZER, "Meeting summarizer", 3, false),
            new AgentCard(ARCHIVED, "Old helper", 2, true),
            new AgentCard(DRAFT_ONLY, "Spec writer", 0, false)));
    private final List<SourceSummary> sources = new ArrayList<>(List.of(
            new SourceSummary(PLAUD, SourceCategory.CAPTURE, Provider.PLAUD, "Plaud (Alex)", "alex", Instant.EPOCH),
            new SourceSummary(UPLOADS, SourceCategory.CAPTURE, Provider.UPLOAD, "Uploads", "", Instant.EPOCH)));
    private final List<UUID> connections = new ArrayList<>(List.of(PLAUD_LIVE));
    private final Map<String, Boolean> reading = new HashMap<>(Map.of("contracts/", true, "old/", false));
    private final InMemoryVersions versions = new InMemoryVersions();
    private final FlowBook book = new FlowBook(repository, versions, () -> workspace.id(), () -> List.copyOf(cards),
            new SourceCatalog() {
                @Override
                public List<SourceSummary> list() {
                    return List.copyOf(sources);
                }

                @Override
                public Optional<SourceSummary> find(UUID sourceId) {
                    return sources.stream().filter(source -> source.id().equals(sourceId)).findFirst();
                }
            }, new PlaudAccess() {
                @Override
                public List<PlaudConnection> connections(UUID workspaceId) {
                    return connections.stream().map(id -> new PlaudConnection(id, "Plaud", false)).toList();
                }

                @Override
                public String call(UUID workspaceId, UUID connectionId, String tool, Map<String, Object> arguments) {
                    throw new UnsupportedOperationException();
                }
            }, new StoredFileLabels() {
                @Override
                public Map<String, ReadingFolder> readingFolders(UUID workspaceId, java.util.Collection<String> folders) {
                    Map<String, ReadingFolder> found = new HashMap<>();
                    folders.stream().filter(reading::containsKey)
                            .forEach(folder -> found.put(folder, new ReadingFolder(folder, UPLOADS, "Uploads", reading.get(folder))));
                    return found;
                }

                @Override
                public Map<UUID, String> sourceNames(UUID workspaceId, java.util.Collection<UUID> sourceIds) {
                    return Map.of();
                }

                @Override
                public Map<String, Document> documents(UUID workspaceId, java.util.Collection<String> references) {
                    return Map.of();
                }
            }, new ImmediateUnitOfWork(), clock);
    private final CreateFlow create = new CreateFlow(book);
    private final ListFlows list = new ListFlows(book);
    private final ReadFlow read = new ReadFlow(book);
    private final SaveFlow save = new SaveFlow(book);
    private final DeleteFlow delete = new DeleteFlow(book);
    private final FlowsUsingAgents users = new FlowsUsingAgents(repository, versions);
    private final FlowVersions publishing = new FlowVersions(book);

    @Test
    void a_new_flow_opens_on_an_empty_canvas_that_needs_a_source() {
        FlowView flow = create.create(" Product meetings ", "Turns meetings into requirements.");

        assertThat(flow.name()).isEqualTo("Product meetings");
        assertThat(flow.draft().boxes()).isEmpty();
        assertThat(flow.revision()).isEqualTo(1);
        assertThat(flow.problems()).extracting(FlowProblem::code).containsExactly("source-missing");
        assertThatThrownBy(() -> create.create("product MEETINGS", null)).isInstanceOf(Conflict.class)
                .hasFieldOrPropertyWithValue("code", "flow.name-taken");
    }

    @Test
    void the_drawing_is_saved_with_the_revision_it_was_based_on() {
        FlowView flow = create.create("Product meetings", null);
        clock.advance(java.time.Duration.ofMinutes(1));

        FlowView saved = save.save(flow.id(), 1, "Product meetings", "", drawing(SUMMARIZER, 3));

        assertThat(saved.revision()).isEqualTo(2);
        assertThat(saved.problems()).isEmpty();
        assertThat(read.get(flow.id()).draft()).isEqualTo(drawing(SUMMARIZER, 3));
        assertThat(save.save(flow.id(), 2, "Product meetings", "", drawing(SUMMARIZER, 3)).revision()).isEqualTo(2);
        assertThatThrownBy(() -> save.save(flow.id(), 1, "Other", "", FlowGraph.EMPTY))
                .isInstanceOf(Conflict.class).hasFieldOrPropertyWithValue("code", "flow.changed");
    }

    @Test
    void an_agent_box_needs_an_agent_that_is_published_at_its_version_and_not_archived() {
        FlowView flow = create.create("Checks", null);

        for (AgentStep step : List.of(new AgentStep(SUMMARIZER, 4), new AgentStep(ARCHIVED, 1),
                // An id this workspace has no agent for, such as another workspace's agent, is never resolved.
                new AgentStep(DRAFT_ONLY, 1), new AgentStep(UUID.randomUUID(), 1))) {
            FlowView saved = save.save(flow.id(), read.get(flow.id()).revision(), "Checks", "",
                    drawing(step.agentId(), step.version()));
            assertThat(saved.problems()).extracting(FlowProblem::code, FlowProblem::boxId)
                    .containsExactly(tuple("agent-unavailable", "agent"));
        }
    }

    @Test
    void the_list_says_when_each_flow_runs_what_it_holds_and_what_is_left_to_fix() {
        FlowView first = create.create("First", null);
        save.save(first.id(), 1, "First", "", drawing(SUMMARIZER, 3));
        clock.advance(java.time.Duration.ofMinutes(1));
        create.create("Second", null);

        assertThat(list.list()).extracting(FlowSummary::name, FlowSummary::runs, FlowSummary::sources,
                FlowSummary::agents, FlowSummary::problems).containsExactly(
                tuple("Second", FlowRuns.On.NEW_ITEMS, 0, 0, 1),
                tuple("First", FlowRuns.On.NEW_ITEMS, 1, 1, 0));
    }

    @Test
    void a_flow_that_runs_an_agent_keeps_it_from_being_deleted_until_the_flow_goes() {
        FlowView flow = create.create("Product meetings", null);
        FlowView saved = save.save(flow.id(), 1, "Product meetings", "", drawing(SUMMARIZER, 3));

        assertThat(users.using(workspace.id(), SUMMARIZER)).extracting(u -> u.kind(), u -> u.name())
                .containsExactly(tuple("FLOW", "Product meetings"));
        assertThat(users.using(workspace.id(), ARCHIVED)).isEmpty();

        assertThatThrownBy(() -> delete.delete(flow.id(), 1)).isInstanceOf(Conflict.class);
        delete.delete(flow.id(), saved.revision());

        assertThat(users.using(workspace.id(), SUMMARIZER)).isEmpty();
        assertThatThrownBy(() -> read.get(flow.id())).isInstanceOf(NotFound.class);
    }

    @Test
    void a_source_that_is_gone_or_only_holds_uploads_is_listed_to_fix() {
        FlowView flow = create.create("Product meetings", null);
        FlowView uploads = save.save(flow.id(), 1, "Product meetings", "", drawing(UPLOADS, SUMMARIZER, 3));

        assertThat(uploads.problems()).extracting(FlowProblem::code, FlowProblem::boxId)
                .containsExactly(tuple("source-unavailable", "start"));
        sources.removeFirst();
        FlowView gone = save.save(flow.id(), uploads.revision(), "Product meetings", "", drawing(PLAUD, SUMMARIZER, 3));
        assertThat(gone.problems()).extracting(FlowProblem::code).containsExactly("source-unavailable");
        assertThat(list.list()).extracting(FlowSummary::problems).containsExactly(1);

        // Another workspace's source id reads as unavailable here, saying nothing about where it exists.
        FlowView foreign = save.save(flow.id(), gone.revision(), "Product meetings", "",
                drawing(UUID.randomUUID(), SUMMARIZER, 3));
        assertThat(foreign.problems()).extracting(FlowProblem::code).containsExactly("source-unavailable");
    }

    @Test
    void a_flow_reads_a_connection_that_plays_source_or_a_folder_agents_can_read() {
        FlowView flow = create.create("Product meetings", null);
        FlowView live = save.save(flow.id(), 1, "Product meetings", "",
                drawing(SourceSettings.connection(PLAUD_LIVE), SUMMARIZER, 3));
        assertThat(live.problems()).isEmpty();
        FlowView folder = save.save(flow.id(), live.revision(), "Product meetings", "",
                drawing(SourceSettings.folder("contracts/"), SUMMARIZER, 3));
        assertThat(folder.problems()).isEmpty();

        // A connection removed or no longer Source, a folder turned off or never on: each listed to fix.
        connections.clear();
        assertThat(read.get(flow.id()).problems()).isEmpty();
        assertThat(save.save(flow.id(), folder.revision(), "Product meetings", "",
                drawing(SourceSettings.connection(PLAUD_LIVE), SUMMARIZER, 3)).problems())
                .extracting(FlowProblem::code).containsExactly("source-unavailable");
        for (String off : List.of("old/", "never/")) {
            FlowView now = read.get(flow.id());
            assertThat(save.save(flow.id(), now.revision(), "Product meetings", "",
                    drawing(SourceSettings.folder(off), SUMMARIZER, 3)).problems())
                    .extracting(FlowProblem::code).containsExactly("source-unavailable");
        }
        assertThat(list.list()).extracting(FlowSummary::problems).containsExactly(1);
    }

    @Test
    void each_workspace_sees_only_its_own_flows() {
        FlowView flow = create.create("Product meetings", null);
        workspace = new FixedWorkspace(UUID.randomUUID());

        assertThat(list.list()).isEmpty();
        assertThatThrownBy(() -> read.get(flow.id())).isInstanceOf(NotFound.class);
        assertThat(create.create("Product meetings", null).name()).isEqualTo("Product meetings");
    }

    private static FlowGraph drawing(UUID agentId, int version) {
        return drawing(PLAUD, agentId, version);
    }

    private static FlowGraph drawing(UUID sourceId, UUID agentId, int version) {
        return drawing(SourceSettings.source(sourceId), agentId, version);
    }

    private static FlowGraph drawing(SourceSettings source, UUID agentId, int version) {
        return new FlowGraph(List.of(
                Box.source("start", 20, 100, source),
                Box.agent("agent", 260, 100, new AgentStep(agentId, version)),
                Box.save("save", 500, 100, new SaveSettings("requirements/", null, null))),
                List.of(new Line("start", "agent"), new Line("agent", "save")));
    }

    @Test
    void publish_keeps_the_draft_as_the_next_version_and_the_draft_says_when_it_changed() {
        FlowView flow = create.create("Product meetings", null);
        assertThat(flow.liveVersion()).isZero();
        assertThat(flow.changed()).isTrue();
        assertThatThrownBy(() -> publishing.publish(flow.id(), flow.revision(), null))
                .hasFieldOrPropertyWithValue("code", "flow-version.empty");
        FlowView drawn = save.save(flow.id(), flow.revision(), flow.name(), "", drawing(SUMMARIZER, 3));

        FlowView v1 = publishing.publish(flow.id(), drawn.revision(), " First version ");
        assertThat(v1.liveVersion()).isEqualTo(1);
        assertThat(v1.changed()).isFalse();
        assertThat(v1.live()).isEqualTo(drawn.draft());
        assertThatThrownBy(() -> publishing.publish(flow.id(), v1.revision(), null)).isInstanceOf(RuleViolation.class)
                .hasFieldOrPropertyWithValue("code", "flow-version.nothing-new");

        // Moving a box is not work: nothing to publish. Another agent version is.
        FlowGraph moved = new FlowGraph(drawn.draft().runs(), drawn.draft().boxes().stream()
                .map(box -> new Box(box.id(), box.kind(), box.x() + 40, box.y(), box.source(), box.agent(), box.save(),
                        box.gate())).toList(), drawn.draft().lines());
        FlowView after = save.save(flow.id(), v1.revision(), flow.name(), "", moved);
        assertThat(after.changed()).isFalse();
        assertThat(list.list().getFirst().liveVersion()).isEqualTo(1);
        assertThat(list.list().getFirst().changed()).isFalse();
        FlowView edited = save.save(flow.id(), after.revision(), flow.name(), "", drawing(SUMMARIZER, 2));
        assertThat(edited.changed()).isTrue();
        assertThat(list.list().getFirst().changed()).isTrue();

        FlowView v2 = publishing.publish(flow.id(), edited.revision(), "Use v2");
        assertThat(v2.liveVersion()).isEqualTo(2);
        assertThat(publishing.list(flow.id())).extracting(FlowVersions.VersionSummary::number).containsExactly(2, 1);
        assertThat(publishing.list(flow.id()).getLast().note()).isEqualTo("First version");
        assertThat(publishing.read(flow.id(), 1).graph()).isEqualTo(drawn.draft());
    }

    @Test
    void a_version_restores_into_the_draft_and_publish_waits_for_problems_and_the_revision() {
        FlowView flow = create.create("Product meetings", null);
        FlowView drawn = save.save(flow.id(), flow.revision(), flow.name(), "", drawing(SUMMARIZER, 3));
        FlowView v1 = publishing.publish(flow.id(), drawn.revision(), null);
        FlowView broken = save.save(flow.id(), v1.revision(), flow.name(), "", drawing(ARCHIVED, 2));
        assertThatThrownBy(() -> publishing.publish(flow.id(), broken.revision(), null))
                .hasFieldOrPropertyWithValue("code", "flow-version.needs-attention");
        assertThatThrownBy(() -> publishing.restore(flow.id(), 1, v1.revision())).isInstanceOf(Conflict.class)
                .hasFieldOrPropertyWithValue("code", "flow.changed");

        FlowView restored = publishing.restore(flow.id(), 1, broken.revision());
        assertThat(restored.draft()).isEqualTo(drawn.draft());
        assertThat(restored.changed()).isFalse();
        assertThatThrownBy(() -> publishing.read(flow.id(), 7)).hasFieldOrPropertyWithValue("code",
                "flow-version.not-found");

        // An agent the live version runs is used, even once the draft no longer runs it.
        save.save(flow.id(), restored.revision(), flow.name(), "", FlowGraph.EMPTY);
        assertThat(users.using(workspace.id(), SUMMARIZER)).hasSize(1);
    }

    private static final class InMemoryFlows implements FlowRepository {

        private final Map<UUID, Flow> flows = new HashMap<>();

        @Override
        public boolean insertIfNameFree(Flow flow) {
            if (nameTaken(flow.workspaceId(), flow.name(), flow.id())) {
                return false;
            }
            flows.put(flow.id(), flow);
            return true;
        }

        @Override
        public boolean update(Flow flow, long expectedRevision) {
            Flow now = flows.get(flow.id());
            if (now == null || now.revision() != expectedRevision) {
                return false;
            }
            flows.put(flow.id(), flow);
            return true;
        }

        @Override
        public Optional<Flow> find(UUID workspaceId, UUID flowId) {
            return Optional.ofNullable(flows.get(flowId)).filter(flow -> flow.workspaceId().equals(workspaceId));
        }

        @Override
        public List<Flow> findAll(UUID workspaceId) {
            return flows.values().stream().filter(flow -> flow.workspaceId().equals(workspaceId))
                    .sorted(Comparator.comparing(Flow::updatedAt).reversed()).toList();
        }

        @Override
        public boolean nameTaken(UUID workspaceId, String name, UUID except) {
            return flows.values().stream().anyMatch(flow -> flow.workspaceId().equals(workspaceId)
                    && flow.name().equalsIgnoreCase(name) && !flow.id().equals(except));
        }

        @Override
        public boolean delete(UUID workspaceId, UUID flowId, long expectedRevision) {
            return find(workspaceId, flowId).filter(flow -> flow.revision() == expectedRevision)
                    .map(flow -> flows.remove(flowId) != null).orElse(false);
        }
    }

    private static final class InMemoryVersions implements FlowVersionRepository {

        private final List<FlowVersion> kept = new ArrayList<>();

        @Override
        public void insert(FlowVersion version) {
            if (find(version.workspaceId(), version.flowId(), version.number()).isPresent()) {
                throw new Conflict("flow.changed", "Taken");
            }
            kept.add(version);
        }

        @Override
        public Optional<FlowVersion> live(UUID workspaceId, UUID flowId) {
            return kept.stream().filter(v -> v.workspaceId().equals(workspaceId) && v.flowId().equals(flowId))
                    .max(Comparator.comparingInt(FlowVersion::number));
        }

        @Override
        public Map<UUID, FlowVersion> live(UUID workspaceId) {
            Map<UUID, FlowVersion> live = new HashMap<>();
            kept.stream().filter(v -> v.workspaceId().equals(workspaceId))
                    .forEach(v -> live.merge(v.flowId(), v, (a, b) -> a.number() > b.number() ? a : b));
            return live;
        }

        @Override
        public Optional<FlowVersion> find(UUID workspaceId, UUID flowId, int number) {
            return kept.stream().filter(v -> v.workspaceId().equals(workspaceId) && v.flowId().equals(flowId)
                    && v.number() == number).findFirst();
        }

        @Override
        public List<Published> list(UUID workspaceId, UUID flowId) {
            return kept.stream().filter(v -> v.workspaceId().equals(workspaceId) && v.flowId().equals(flowId))
                    .sorted(Comparator.comparingInt(FlowVersion::number).reversed())
                    .map(v -> new Published(v.number(), v.note(), v.publishedAt())).toList();
        }

        @Override
        public Map<Integer, Integer> runCounts(UUID workspaceId, UUID flowId) {
            return Map.of();
        }
    }
}
