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
import java.util.Set;
import java.util.UUID;
import com.conxist.agents.AgentCards.AgentCard;
import com.conxist.connectors.LiveRepositories;
import com.conxist.connectors.PlaudAccess;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.flows.domain.AgentStep;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowProblem;
import com.conxist.flows.domain.InvalidFlow;
import com.conxist.flows.domain.Line;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.FlowRuns;
import com.conxist.flows.domain.RepositoryRead;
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
    private static final UUID GITHUB = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID NOT_READY = UUID.fromString("00000000-0000-0000-0000-0000000000a3");

    private final InMemoryFlows repository = new InMemoryFlows();
    private final TestClock.Moving clock = TestClock.moving();
    private FixedWorkspace workspace = FixedWorkspace.standard();
    private final List<AgentCard> cards = new ArrayList<>(List.of(
            new AgentCard(SUMMARIZER, "Meeting summarizer", true, false),
            new AgentCard(ARCHIVED, "Old helper", true, true),
            new AgentCard(NOT_READY, "Spec writer", false, false)));
    private final List<SourceSummary> sources = new ArrayList<>(List.of(
            new SourceSummary(PLAUD, SourceCategory.CAPTURE, Provider.PLAUD, "Plaud (Alex)", "alex", Instant.EPOCH),
            new SourceSummary(UPLOADS, SourceCategory.CAPTURE, Provider.UPLOAD, "Uploads", "", Instant.EPOCH)));
    private final List<UUID> connections = new ArrayList<>(List.of(PLAUD_LIVE));
    private final List<UUID> repositories = new ArrayList<>(List.of(GITHUB));
    private final Map<String, Boolean> reading = new HashMap<>(Map.of("contracts/", true, "old/", false));
    /** Folders on this computer a flow can save in now (ADR 0067). */
    private final java.util.Set<String> reachable = new java.util.HashSet<>(java.util.Set.of("/Users/alex/Documents/"));
    private final FlowRunFakes.Files computerFiles = new FlowRunFakes.Files(reachable);
    private final FlowBook book = new FlowBook(repository, () -> workspace.id(), () -> List.copyOf(cards),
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
            }, new LiveRepositories() {
                @Override
                public Set<UUID> connections(UUID workspaceId) {
                    return Set.copyOf(repositories);
                }

                @Override
                public Optional<Item> newestPullRequest(UUID connectionId, String repository) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Optional<Item> newestCommits(UUID connectionId, String repository, String branch) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Optional<String> text(UUID connectionId, String repository, String itemId) {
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
            }, computerFiles, new ImmediateUnitOfWork(), clock);
    private final CreateFlow create = new CreateFlow(book);
    private final ListFlows list = new ListFlows(book);
    private final ReadFlow read = new ReadFlow(book);
    private final SaveFlow save = new SaveFlow(book);
    private final DeleteFlow delete = new DeleteFlow(book);
    private final FlowsUsingAgents users = new FlowsUsingAgents(repository);

    @Test
    void a_new_flow_opens_on_an_empty_canvas_that_needs_a_source() {
        FlowView flow = create.create(" Product meetings ", "Turns meetings into requirements.");

        assertThat(flow.name()).isEqualTo("Product meetings");
        assertThat(flow.graph().boxes()).isEmpty();
        assertThat(flow.revision()).isEqualTo(1);
        assertThat(flow.problems()).extracting(FlowProblem::code).containsExactly("source-missing");
        assertThatThrownBy(() -> create.create("product MEETINGS", null)).isInstanceOf(Conflict.class)
                .hasFieldOrPropertyWithValue("code", "flow.name-taken");
    }

    @Test
    void the_drawing_is_saved_with_the_revision_it_was_based_on() {
        FlowView flow = create.create("Product meetings", null);
        clock.advance(java.time.Duration.ofMinutes(1));

        FlowView saved = save.save(flow.id(), 1, "Product meetings", "", drawing(SUMMARIZER));

        assertThat(saved.revision()).isEqualTo(2);
        assertThat(saved.problems()).isEmpty();
        assertThat(read.get(flow.id()).graph()).isEqualTo(drawing(SUMMARIZER));
        assertThat(save.save(flow.id(), 2, "Product meetings", "", drawing(SUMMARIZER)).revision()).isEqualTo(2);
        assertThatThrownBy(() -> save.save(flow.id(), 1, "Other", "", FlowGraph.EMPTY))
                .isInstanceOf(Conflict.class).hasFieldOrPropertyWithValue("code", "flow.changed");
    }

    @Test
    void an_agent_box_needs_an_agent_that_is_there_not_archived_and_ready() {
        FlowView flow = create.create("Checks", null);

        // An id this workspace has no agent for, such as another workspace's agent, is never resolved.
        for (UUID agent : List.of(ARCHIVED, UUID.randomUUID())) {
            FlowView saved = save.save(flow.id(), read.get(flow.id()).revision(), "Checks", "", drawing(agent));
            assertThat(saved.problems()).extracting(FlowProblem::code, FlowProblem::boxId)
                    .containsExactly(tuple("agent-unavailable", "agent"));
        }
        FlowView notReady = save.save(flow.id(), read.get(flow.id()).revision(), "Checks", "", drawing(NOT_READY));
        assertThat(notReady.problems()).extracting(FlowProblem::code, FlowProblem::boxId)
                .containsExactly(tuple("agent-not-ready", "agent"));
    }

    @Test
    void a_save_box_on_this_computer_needs_a_folder_it_can_reach_now() {
        FlowView flow = create.create("To my Mac", null);
        FlowGraph toMac = new FlowGraph(List.of(
                Box.source("start", 20, 100, SourceSettings.source(PLAUD)),
                Box.agent("agent", 260, 100, new AgentStep(SUMMARIZER)),
                Box.save("save", 500, 100, new SaveSettings("/Users/alex/Documents", null, null,
                        SaveSettings.Place.COMPUTER))),
                List.of(new Line("start", "agent"), new Line("agent", "save")));

        FlowView saved = save.save(flow.id(), 1, "To my Mac", "", toMac);
        assertThat(saved.problems()).isEmpty();
        assertThat(saved.graph().boxes().get(2).save().folder()).isEqualTo("/Users/alex/Documents/");

        // Moved, deleted, or no longer allowed: the box needs attention and the flow can't run.
        reachable.clear();
        assertThat(read.get(flow.id()).problems()).extracting(FlowProblem::code, FlowProblem::boxId)
                .containsExactly(tuple("folder-unavailable", "save"));
        // A hidden folder or a relative path is never taken as a folder on the computer.
        for (String folder : List.of("/Users/alex/.ssh/", "Documents/", "/Users/alex/../root/")) {
            assertThatThrownBy(() -> new SaveSettings(folder, null, null, SaveSettings.Place.COMPUTER))
                    .isInstanceOf(InvalidFlow.class).hasFieldOrPropertyWithValue("code", "flow.folder-invalid");
        }
    }

    @Test
    void the_list_says_when_each_flow_runs_what_it_holds_and_what_is_left_to_fix() {
        FlowView first = create.create("First", null);
        save.save(first.id(), 1, "First", "", drawing(SUMMARIZER));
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
        FlowView saved = save.save(flow.id(), 1, "Product meetings", "", drawing(SUMMARIZER));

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
        FlowView uploads = save.save(flow.id(), 1, "Product meetings", "", drawing(UPLOADS, SUMMARIZER));

        assertThat(uploads.problems()).extracting(FlowProblem::code, FlowProblem::boxId)
                .containsExactly(tuple("source-unavailable", "start"));
        sources.removeFirst();
        FlowView gone = save.save(flow.id(), uploads.revision(), "Product meetings", "", drawing(PLAUD, SUMMARIZER));
        assertThat(gone.problems()).extracting(FlowProblem::code).containsExactly("source-unavailable");
        assertThat(list.list()).extracting(FlowSummary::problems).containsExactly(1);

        // Another workspace's source id reads as unavailable here, saying nothing about where it exists.
        FlowView foreign = save.save(flow.id(), gone.revision(), "Product meetings", "",
                drawing(UUID.randomUUID(), SUMMARIZER));
        assertThat(foreign.problems()).extracting(FlowProblem::code).containsExactly("source-unavailable");
    }

    @Test
    void a_flow_reads_a_connection_that_plays_source_or_a_folder_agents_can_read() {
        FlowView flow = create.create("Product meetings", null);
        FlowView live = save.save(flow.id(), 1, "Product meetings", "",
                drawing(SourceSettings.connection(PLAUD_LIVE), SUMMARIZER));
        assertThat(live.problems()).isEmpty();
        FlowView folder = save.save(flow.id(), live.revision(), "Product meetings", "",
                drawing(SourceSettings.folder("contracts/"), SUMMARIZER));
        assertThat(folder.problems()).isEmpty();

        // A connection removed or no longer Source, a folder turned off or never on: each listed to fix.
        connections.clear();
        assertThat(read.get(flow.id()).problems()).isEmpty();
        assertThat(save.save(flow.id(), folder.revision(), "Product meetings", "",
                drawing(SourceSettings.connection(PLAUD_LIVE), SUMMARIZER)).problems())
                .extracting(FlowProblem::code).containsExactly("source-unavailable");
        for (String off : List.of("old/", "never/")) {
            FlowView now = read.get(flow.id());
            assertThat(save.save(flow.id(), now.revision(), "Product meetings", "",
                    drawing(SourceSettings.folder(off), SUMMARIZER)).problems())
                    .extracting(FlowProblem::code).containsExactly("source-unavailable");
        }
        assertThat(list.list()).extracting(FlowSummary::problems).containsExactly(1);
    }

    @Test
    void a_flow_reads_a_repository_of_a_connection_that_plays_repository_once_it_is_picked() {
        FlowView flow = create.create("Pull requests", null);
        FlowView unpicked = save.save(flow.id(), 1, "Pull requests", "",
                drawing(SourceSettings.repository(GITHUB, RepositoryRead.NOT_PICKED), SUMMARIZER));
        assertThat(unpicked.problems()).extracting(FlowProblem::code).containsExactly("repository-not-picked");

        SourceSettings pulls = SourceSettings.repository(GITHUB,
                new RepositoryRead("acme/web-app", RepositoryRead.Reads.PULL_REQUESTS, "ignored"));
        FlowView picked = save.save(flow.id(), unpicked.revision(), "Pull requests", "", drawing(pulls, SUMMARIZER));
        assertThat(picked.problems()).isEmpty();
        // A branch is only for commits.
        assertThat(read.get(flow.id()).graph().boxes().getFirst().source().repository().branch()).isNull();

        // A connection that is gone or no longer plays Repository, or a Plaud connection, is not one to read.
        repositories.clear();
        assertThat(read.get(flow.id()).problems()).extracting(FlowProblem::code).containsExactly("source-unavailable");
        FlowView throughPlaud = save.save(flow.id(), picked.revision(), "Pull requests", "",
                drawing(SourceSettings.repository(PLAUD_LIVE, pulls.repository()), SUMMARIZER));
        assertThat(throughPlaud.problems()).extracting(FlowProblem::code).containsExactly("source-unavailable");
    }

    @Test
    void each_workspace_sees_only_its_own_flows() {
        FlowView flow = create.create("Product meetings", null);
        workspace = new FixedWorkspace(UUID.randomUUID());

        assertThat(list.list()).isEmpty();
        assertThatThrownBy(() -> read.get(flow.id())).isInstanceOf(NotFound.class);
        assertThat(create.create("Product meetings", null).name()).isEqualTo("Product meetings");
    }

    private static FlowGraph drawing(UUID agentId) {
        return drawing(PLAUD, agentId);
    }

    private static FlowGraph drawing(UUID sourceId, UUID agentId) {
        return drawing(SourceSettings.source(sourceId), agentId);
    }

    private static FlowGraph drawing(SourceSettings source, UUID agentId) {
        return new FlowGraph(List.of(
                Box.source("start", 20, 100, source),
                Box.agent("agent", 260, 100, new AgentStep(agentId)),
                Box.save("save", 500, 100, new SaveSettings("requirements/", null, null))),
                List.of(new Line("start", "agent"), new Line("agent", "save")));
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
}
