package com.conxist.flows.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import com.conxist.capture.DocumentOrigin;
import com.conxist.capture.MeetingLibrary;
import com.conxist.connectors.FolderFiles;
import com.conxist.connectors.LiveMeetings;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.flows.domain.AgentStep;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.BoxState;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowRun;
import com.conxist.flows.domain.Line;
import com.conxist.flows.domain.RunEvent;
import com.conxist.flows.domain.RunStatus;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.SourceSettings;
import com.conxist.platform.WorkspaceScope;
import com.conxist.runs.AgentRuns;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class FlowRunnerTest {

    private static final UUID WORKSPACE = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID SOURCE = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID LIVE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID READER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID WRITER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID JOINER = UUID.fromString("00000000-0000-0000-0000-0000000000a3");
    private static final Instant NOW = Instant.parse("2026-12-08T10:42:00Z");

    private final Runs runs = new Runs();
    private final Agents agents = new Agents();
    private final Files files = new Files();
    private final Library library = new Library();
    private final List<UUID> workspacesSeen = new CopyOnWriteArrayList<>();
    private ExecutorService pool;

    @AfterEach
    void stopPool() {
        if (pool != null) {
            pool.shutdownNow();
        }
    }

    @Test
    void a_chain_reads_the_newest_meeting_runs_the_agent_on_it_and_saves_the_answer() {
        FlowRun run = start(new FlowGraph(List.of(source("src"), agent("ag", READER), save("save")),
                List.of(new Line("src", "ag"), new Line("ag", "save"))), Runnable::run);

        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(runs.states(run)).containsExactly(Map.entry("src", BoxState.DONE), Map.entry("ag", BoxState.DONE),
                Map.entry("save", BoxState.DONE));
        assertThat(agents.handed).containsExactly("Kickoff|Ana: we need guest checkout.");
        assertThat(runs.ranOn.get(run.id())).isEqualTo("Kickoff");
        assertThat(files.saved).containsExactly("requirements/2026-12-08 Kickoff.md=Answer of " + READER);
        assertThat(runs.kinds(run)).containsExactly(RunEvent.Kind.RUN_STARTED, RunEvent.Kind.BOX_STARTED,
                RunEvent.Kind.SOURCE_READ, RunEvent.Kind.BOX_DONE, RunEvent.Kind.BOX_STARTED,
                RunEvent.Kind.TOOL_CALLED, RunEvent.Kind.BOX_DONE, RunEvent.Kind.BOX_STARTED,
                RunEvent.Kind.FILE_SAVED, RunEvent.Kind.BOX_DONE, RunEvent.Kind.RUN_ENDED);
        assertThat(runs.boxes.get(run.id()).get("ag").answer()).isEqualTo("Answer of " + READER);
        assertThat(runs.boxes.get(run.id()).get("ag").toolCalls()).isEqualTo(1);
        assertThat(workspacesSeen).isNotEmpty().allMatch(WORKSPACE::equals);
    }

    @Test
    void boxes_ready_together_run_at_the_same_time_and_a_box_waits_for_every_box_into_it() throws Exception {
        CountDownLatch bothStarted = new CountDownLatch(2);
        agents.beforeAnswer = agentId -> {
            if (!agentId.equals(JOINER)) {
                bothStarted.countDown();
                await(bothStarted);
            }
        };
        pool = Executors.newFixedThreadPool(4);
        FlowRun run = start(new FlowGraph(List.of(source("src"), agent("a", READER), agent("b", WRITER),
                        agent("join", JOINER)),
                List.of(new Line("src", "a"), new Line("src", "b"), new Line("a", "join"), new Line("b", "join"))),
                pool);

        runs.awaitEnd(run);
        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(runs.event(run, "a", RunEvent.Kind.BOX_STARTED).detail().get("alongside")).isEqualTo(List.of("b"));
        assertThat(runs.event(run, "join", RunEvent.Kind.BOX_WAITING).detail().get("for")).asList().hasSize(1);
        assertThat(agents.handed.getLast()).startsWith("Kickoff|From Reader v1:\nAnswer of " + READER)
                .contains("From Writer v2:\nAnswer of " + WRITER);
    }

    @Test
    void a_box_that_fails_keeps_the_boxes_after_it_from_running_and_the_run_ends_failed() {
        agents.failing = WRITER;
        FlowRun run = start(new FlowGraph(List.of(source("src"), agent("a", READER), agent("b", WRITER),
                        save("save")),
                List.of(new Line("src", "a"), new Line("src", "b"), new Line("b", "save"))), Runnable::run);

        assertThat(runs.status(run)).isEqualTo(RunStatus.FAILED);
        assertThat(runs.states(run)).containsEntry("a", BoxState.DONE).containsEntry("b", BoxState.FAILED)
                .containsEntry("save", BoxState.NOT_RUN);
        assertThat(runs.boxes.get(run.id()).get("b").failure()).isEqualTo("flow-run.no-answer.STEP_LIMIT");
        assertThat(runs.event(run, "save", RunEvent.Kind.BOX_NOT_RUN).detail()).containsEntry("after", "b");
        assertThat(files.saved).isEmpty();
    }

    @Test
    void tools_that_change_things_are_named_as_left_out() {
        agents.leftOut = List.of("write_file");
        FlowRun run = start(new FlowGraph(List.of(source("src"), agent("ag", READER)), List.of(new Line("src", "ag"))),
                Runnable::run);

        assertThat(runs.event(run, "ag", RunEvent.Kind.TOOLS_LEFT_OUT).detail())
                .containsEntry("tools", List.of("write_file"));
    }

    @Test
    void a_source_with_nothing_in_it_fails_with_a_reason_and_a_live_connection_reads_its_newest_recording() {
        FlowRun empty = start(new FlowGraph(List.of(Box.source("src", 20, 100, SourceSettings.source(UUID.randomUUID())),
                agent("ag", READER)), List.of(new Line("src", "ag"))), Runnable::run);
        assertThat(runs.boxes.get(empty.id()).get("src").failure()).isEqualTo("flow-run.source-empty");
        assertThat(runs.states(empty)).containsEntry("ag", BoxState.NOT_RUN);

        FlowRun live = start(new FlowGraph(List.of(Box.source("src", 20, 100, SourceSettings.connection(LIVE)),
                agent("ag", READER)), List.of(new Line("src", "ag"))), Runnable::run);
        assertThat(runs.status(live)).isEqualTo(RunStatus.DONE);
        assertThat(agents.handed.getLast()).isEqualTo("Standup|Bo: ship Friday.");
    }

    @Test
    void a_save_box_adds_the_time_when_the_name_is_taken() {
        files.taken.add("requirements/2026-12-08 Kickoff.md");
        FlowRun run = start(new FlowGraph(List.of(source("src"), agent("ag", READER), save("save")),
                List.of(new Line("src", "ag"), new Line("ag", "save"))), Runnable::run);

        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(files.saved).containsExactly("requirements/2026-12-08 Kickoff 10-42.md=Answer of " + READER);
    }

    @Test
    void a_stopped_run_starts_no_new_box() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch inside = new CountDownLatch(1);
        agents.beforeAnswer = agentId -> {
            inside.countDown();
            await(release);
        };
        pool = Executors.newFixedThreadPool(2);
        FlowRunner runner = runner(pool);
        FlowRun run = run(new FlowGraph(List.of(source("src"), agent("a", READER), agent("b", WRITER)),
                List.of(new Line("src", "a"), new Line("a", "b"))));
        runner.start(run, "Product meetings");
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(runner.stop(run.id())).isTrue();
        release.countDown();
        runs.awaitEnd(run);

        assertThat(runs.status(run)).isEqualTo(RunStatus.STOPPED);
        assertThat(runs.states(run)).containsEntry("a", BoxState.DONE).containsEntry("b", BoxState.NOT_RUN);
        assertThat(runner.stop(run.id())).isFalse();
    }

    @Test
    void a_run_deleted_with_its_flow_stops_and_saves_nothing() {
        agents.beforeAnswer = agentId -> runs.kept.clear();
        FlowRun run = run(new FlowGraph(List.of(source("src"), agent("ag", READER), save("save")),
                List.of(new Line("src", "ag"), new Line("ag", "save"))));
        FlowRunner runner = runner(Runnable::run);
        runner.start(run, "Product meetings");

        assertThat(files.saved).isEmpty();
        assertThat(runs.states(run)).containsEntry("save", BoxState.WAITING);
        assertThat(runner.stop(run.id())).isFalse();
    }

    @Test
    void a_run_cut_short_by_a_restart_continues_without_running_finished_boxes_again() {
        FlowRun run = cutShort(new FlowGraph(List.of(source("src"), agent("a", READER), agent("b", WRITER),
                        save("save")),
                List.of(new Line("src", "a"), new Line("a", "b"), new Line("b", "save"))),
                Map.of("src", BoxState.DONE, "a", BoxState.DONE, "b", BoxState.RUNNING), library.meeting.toString());
        FlowRunner runner = runner(Runnable::run);

        assertThat(runner.markCutShort()).isEqualTo(1);
        assertThat(runs.status(run)).isEqualTo(RunStatus.STOPPED);
        assertThat(runs.event(run, null, RunEvent.Kind.RUN_CUT_SHORT).detail()).containsEntry("running", List.of("b"));
        assertThat(com.conxist.flows.domain.CutShort.of(RunStatus.STOPPED, runs.events(run.id(), 0))).isTrue();

        runs.reopen(WORKSPACE, run.id());
        runner.resume(run, "Product meetings", runs.boxes(run.id()), runs.events(run.id(), 0));

        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(agents.handed).containsExactly("Kickoff|Kept answer of a");
        assertThat(files.saved).containsExactly("requirements/2026-12-08 Kickoff.md=Answer of " + WRITER);
        assertThat(runs.event(run, null, RunEvent.Kind.RUN_CONTINUED).detail()).containsEntry("from", List.of("b"));
        assertThat(com.conxist.flows.domain.CutShort.of(RunStatus.DONE, runs.events(run.id(), 0))).isFalse();
        List<Integer> seqs = runs.events.get(run.id()).stream().map(RunEvent::seq).toList();
        assertThat(seqs).doesNotHaveDuplicates();
    }

    @Test
    void a_run_continues_once_however_often_continue_is_asked() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        agents.beforeAnswer = agentId -> await(release);
        pool = Executors.newFixedThreadPool(2);
        FlowRun run = cutShort(new FlowGraph(List.of(source("src"), agent("a", READER)), List.of(new Line("src", "a"))),
                Map.of("src", BoxState.DONE, "a", BoxState.RUNNING), library.meeting.toString());
        FlowRunner runner = runner(pool);
        runner.markCutShort();
        runs.reopen(WORKSPACE, run.id());
        runner.resume(run, "Product meetings", runs.boxes(run.id()), runs.events(run.id(), 0));

        assertThat(runner.running(run.id())).isTrue();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> runs.reopen(WORKSPACE, run.id()))
                .isInstanceOf(com.conxist.platform.Conflict.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> runner.resume(run, "Product meetings",
                runs.boxes(run.id()), runs.events(run.id(), 0))).isInstanceOf(com.conxist.platform.Conflict.class);
        // A run this ConXist runs is never taken for one a restart cut short.
        assertThat(runner.markCutShort()).isZero();
        release.countDown();
        runs.awaitEnd(run);
        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(agents.handed).hasSize(1);
    }

    @Test
    void a_box_after_a_source_reads_the_same_item_again_never_the_newest() {
        FlowRun kept = cutShort(new FlowGraph(List.of(source("src"), agent("a", READER), agent("b", WRITER)),
                List.of(new Line("src", "a"), new Line("src", "b"))),
                Map.of("src", BoxState.DONE, "a", BoxState.DONE, "b", BoxState.RUNNING), library.meeting.toString());
        resume(kept);
        assertThat(runs.status(kept)).isEqualTo(RunStatus.DONE);
        assertThat(runs.events.get(kept.id()).stream().filter(e -> e.kind() == RunEvent.Kind.SOURCE_READ
                && Boolean.TRUE.equals(e.detail().get("again")))).hasSize(1);
        assertThat(agents.handed).containsExactly("Kickoff|Ana: we need guest checkout.");

        FlowRun live = cutShort(new FlowGraph(List.of(Box.source("src", 20, 100, SourceSettings.connection(LIVE)),
                        agent("a", READER)), List.of(new Line("src", "a"))),
                Map.of("src", BoxState.DONE, "a", BoxState.RUNNING), "f0");
        resume(live);
        assertThat(agents.handed.getLast()).isEqualTo("Kickoff|Bo: an older standup.");
    }

    @Test
    void a_source_item_that_is_gone_fails_the_box_that_needs_it_with_a_reason() {
        FlowRun run = cutShort(new FlowGraph(List.of(source("src"), agent("a", READER)),
                List.of(new Line("src", "a"))), Map.of("src", BoxState.DONE, "a", BoxState.RUNNING),
                UUID.randomUUID().toString());
        resume(run);

        assertThat(runs.status(run)).isEqualTo(RunStatus.FAILED);
        assertThat(runs.boxes.get(run.id()).get("a").failure()).isEqualTo("flow-run.source-item-gone");
        assertThat(agents.handed).isEmpty();
    }

    @Test
    void a_save_box_that_wrote_its_file_before_the_restart_does_not_write_again() {
        FlowRun run = cutShort(new FlowGraph(List.of(source("src"), agent("a", READER), save("save")),
                        List.of(new Line("src", "a"), new Line("a", "save"))),
                Map.of("src", BoxState.DONE, "a", BoxState.DONE, "save", BoxState.RUNNING), library.meeting.toString());
        runs.addEvent(run.id(), new RunEvent(9, NOW, "save", RunEvent.Kind.FILE_SAVED, Map.of("path", "x.md")));
        resume(run);

        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(runs.states(run)).containsEntry("save", BoxState.DONE);
        assertThat(files.saved).isEmpty();
    }

    /** A run as a restart left it: some boxes done, one running, and its source's read in the log. */
    private FlowRun cutShort(FlowGraph graph, Map<String, BoxState> states, String item) {
        FlowRun run = run(graph);
        runs.ranOn(run.id(), "Kickoff");
        FlowRun withTitle = new FlowRun(run.id(), run.workspaceId(), run.flowId(), RunStatus.RUNNING,
                run.startedBy(), run.startedAt(), null, run.graph(), run.labels(), "Kickoff");
        runs.kept.put(run.id(), withTitle);
        runs.addEvent(run.id(), new RunEvent(1, NOW, null, RunEvent.Kind.RUN_STARTED, Map.of("by", "BY_HAND")));
        states.forEach((id, state) -> {
            BoxRun box = BoxRun.waiting(id).running(NOW);
            if (state == BoxState.DONE) {
                box = box.done(NOW, id.equals("src") || id.equals("save") ? null : "Kept answer of " + id, 0);
            }
            runs.saveBox(run.id(), box);
        });
        runs.addEvent(run.id(), new RunEvent(2, NOW, "src", RunEvent.Kind.SOURCE_READ, Map.of("item", item,
                "sourceId", SOURCE.toString(), "characters", 20)));
        return withTitle;
    }

    private void resume(FlowRun run) {
        FlowRunner runner = runner(Runnable::run);
        runner.markCutShort();
        runs.reopen(WORKSPACE, run.id());
        runner.resume(run, "Product meetings", runs.boxes(run.id()), runs.events(run.id(), 0));
    }

    private FlowRun start(FlowGraph graph, java.util.concurrent.Executor executor) {
        FlowRun run = run(graph);
        runner(executor).start(run, "Product meetings");
        if (executor != pool) {
            assertThat(runs.ended).containsKey(run.id());
        }
        return run;
    }

    private FlowRun run(FlowGraph graph) {
        Map<String, String> labels = new LinkedHashMap<>();
        graph.boxes().stream().filter(box -> box.agent() != null).forEach(box -> labels.put(box.id(),
                agents.names.get(box.agent().agentId()) + " v" + box.agent().version()));
        FlowRun run = new FlowRun(UUID.randomUUID(), WORKSPACE, UUID.randomUUID(), RunStatus.RUNNING,
                FlowRun.BY_HAND, NOW, null, graph, labels, null);
        runs.insert(run, graph.boxes().stream().map(box -> BoxRun.waiting(box.id())).toList());
        return run;
    }

    private FlowRunner runner(java.util.concurrent.Executor executor) {
        return new FlowRunner(runs, agents, library, new Live(), new NoFolders(), files, executor,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Box source(String id) {
        return Box.source(id, 20, 100, SourceSettings.source(SOURCE));
    }

    private Box agent(String id, UUID agentId) {
        return Box.agent(id, 260, 100, new AgentStep(agentId, agentId.equals(WRITER) ? 2 : 1));
    }

    private static Box save(String id) {
        return Box.save(id, 500, 100, new SaveSettings("requirements/", null, null));
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private final class Agents implements AgentRuns {

        final Map<UUID, String> names = Map.of(READER, "Reader", WRITER, "Writer", JOINER, "Joiner");
        final List<String> handed = new CopyOnWriteArrayList<>();
        volatile UUID failing;
        volatile List<String> leftOut = List.of();
        volatile Consumer<UUID> beforeAnswer = agentId -> {
        };

        @Override
        public Result run(UUID agentId, int version, String title, String text, Consumer<Step> onStep) {
            workspacesSeen.add(WorkspaceScope.current().orElse(null));
            handed.add(title + "|" + text);
            beforeAnswer.accept(agentId);
            onStep.accept(new Step("MODEL", "claude-sonnet-5-5", true, null, 5));
            onStep.accept(new Step("TOOL", "list_meetings", true, null, 3));
            if (agentId.equals(failing)) {
                return new Result("STEP_LIMIT", null, "claude-sonnet-5-5", List.of(), leftOut, 0, 1, 8);
            }
            return new Result("ANSWERED", "Answer of " + agentId, "claude-sonnet-5-5", List.of(), leftOut, 0, 1, 8);
        }
    }

    private static final class Library implements MeetingLibrary {

        final UUID meeting = UUID.randomUUID();

        @Override
        public List<Entry> list(UUID sourceId) {
            return SOURCE.equals(sourceId)
                    ? List.of(new Entry(meeting, SOURCE, "Kickoff", DocumentOrigin.UPLOAD, NOW, null, 30))
                    : List.of();
        }

        @Override
        public Optional<Text> read(UUID sourceId, UUID meetingId) {
            return SOURCE.equals(sourceId) && meeting.equals(meetingId)
                    ? Optional.of(new Text(meeting, SOURCE, "Kickoff", DocumentOrigin.UPLOAD,
                            "Ana: we need guest checkout."))
                    : Optional.empty();
        }
    }

    private static final class Live implements LiveMeetings {
        @Override
        public Optional<Meeting> newest(UUID connectionId) {
            return LIVE.equals(connectionId) ? Optional.of(new Meeting("f1", "Standup", NOW, "Bo: ship Friday."))
                    : Optional.empty();
        }

        @Override
        public Optional<String> text(UUID connectionId, String meetingId) {
            return LIVE.equals(connectionId) && "f0".equals(meetingId) ? Optional.of("Bo: an older standup.")
                    : Optional.empty();
        }
    }

    private static final class NoFolders implements StoredFileLabels {
        @Override
        public Map<String, ReadingFolder> readingFolders(UUID workspaceId, Collection<String> folders) {
            return Map.of();
        }

        @Override
        public Map<UUID, String> sourceNames(UUID workspaceId, Collection<UUID> sourceIds) {
            return Map.of();
        }

        @Override
        public Map<String, Document> documents(UUID workspaceId, Collection<String> references) {
            return Map.of();
        }
    }

    private static final class Files implements FolderFiles {

        final List<String> saved = new CopyOnWriteArrayList<>();
        final List<String> taken = new ArrayList<>();

        @Override
        public String put(String folder, String name, byte[] content, boolean replace) {
            saved.add(folder + name + "=" + new String(content, java.nio.charset.StandardCharsets.UTF_8));
            return folder + name;
        }

        @Override
        public boolean taken(String folder, String name) {
            return taken.contains(folder + name);
        }
    }

    /** Keeps runs in memory, as the adapter would in PostgreSQL. */
    private static final class Runs implements FlowRunRepository {

        final Map<UUID, Map<String, BoxRun>> boxes = new ConcurrentHashMap<>();
        final Map<UUID, List<RunEvent>> events = new ConcurrentHashMap<>();
        final Map<UUID, RunStatus> ended = new ConcurrentHashMap<>();
        final Map<UUID, String> ranOn = new ConcurrentHashMap<>();
        final Map<UUID, CountDownLatch> endings = new ConcurrentHashMap<>();
        final Map<UUID, FlowRun> kept = new ConcurrentHashMap<>();

        @Override
        public void insert(FlowRun run, List<BoxRun> list) {
            kept.put(run.id(), run);
            Map<String, BoxRun> byId = Collections.synchronizedMap(new LinkedHashMap<>());
            list.forEach(box -> byId.put(box.boxId(), box));
            boxes.put(run.id(), byId);
            events.put(run.id(), new CopyOnWriteArrayList<>());
            endings.put(run.id(), new CountDownLatch(1));
        }

        @Override
        public void saveBox(UUID runId, BoxRun box) {
            boxes.get(runId).put(box.boxId(), box);
        }

        @Override
        public void addEvent(UUID runId, RunEvent event) {
            events.get(runId).add(event);
        }

        @Override
        public void ranOn(UUID runId, String text) {
            ranOn.put(runId, text);
        }

        @Override
        public void end(UUID runId, RunStatus status, Instant at) {
            ended.put(runId, status);
            endings.get(runId).countDown();
        }

        @Override
        public Optional<FlowRun> find(UUID workspaceId, UUID flowId, UUID runId) {
            return Optional.ofNullable(kept.get(runId));
        }

        @Override
        public List<FlowRun> list(UUID workspaceId, UUID flowId, int max) {
            return List.of();
        }

        @Override
        public List<BoxRun> boxes(UUID runId) {
            return List.copyOf(boxes.get(runId).values());
        }

        @Override
        public List<RunEvent> events(UUID runId, int afterSeq) {
            return events.get(runId).stream().filter(event -> event.seq() > afterSeq).toList();
        }

        @Override
        public boolean running(UUID workspaceId, UUID flowId) {
            return false;
        }

        @Override
        public List<UUID> runningIds() {
            return kept.keySet().stream().filter(id -> !ended.containsKey(id)).toList();
        }

        @Override
        public void reopen(UUID workspaceId, UUID runId) {
            if (ended.get(runId) != RunStatus.STOPPED) {
                throw new com.conxist.platform.Conflict("flow-run.already-running", "Running already.");
            }
            ended.remove(runId);
            endings.put(runId, new CountDownLatch(1));
        }

        @Override
        public boolean stopRunning(UUID runId, Instant at) {
            if (ended.containsKey(runId)) {
                return false;
            }
            boxes.get(runId).replaceAll((boxId, box) -> box.state() == BoxState.WAITING
                    || box.state() == BoxState.RUNNING ? box.notRun() : box);
            ended.put(runId, RunStatus.STOPPED);
            return true;
        }

        @Override
        public int deleteStartedBefore(UUID workspaceId, Instant before) {
            return 0;
        }

        void awaitEnd(FlowRun run) throws InterruptedException {
            assertThat(endings.get(run.id()).await(5, TimeUnit.SECONDS)).isTrue();
            // The last log line is written just after the run ends.
            for (int tries = 0; tries < 50 && kinds(run).getLast() != RunEvent.Kind.RUN_ENDED; tries++) {
                Thread.sleep(20);
            }
        }

        RunStatus status(FlowRun run) {
            return ended.get(run.id());
        }

        Map<String, BoxState> states(FlowRun run) {
            Map<String, BoxState> states = new LinkedHashMap<>();
            boxes.get(run.id()).forEach((id, box) -> states.put(id, box.state()));
            return states;
        }

        List<RunEvent.Kind> kinds(FlowRun run) {
            return events.get(run.id()).stream().sorted(java.util.Comparator.comparingInt(RunEvent::seq))
                    .map(RunEvent::kind).toList();
        }

        RunEvent event(FlowRun run, String boxId, RunEvent.Kind kind) {
            return events.get(run.id()).stream()
                    .filter(e -> java.util.Objects.equals(boxId, e.boxId()) && e.kind() == kind).findFirst()
                    .orElseThrow(() -> new AssertionError("No " + kind + " for " + boxId));
        }
    }
}
