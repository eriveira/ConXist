package com.conxist.flows.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import com.conxist.capture.DocumentOrigin;
import com.conxist.capture.MeetingLibrary;
import com.conxist.connectors.FolderFiles;
import com.conxist.connectors.LiveMeetings;
import com.conxist.connectors.LiveRepositories;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.BoxState;
import com.conxist.flows.domain.FlowRun;
import com.conxist.flows.domain.GateCheck;
import com.conxist.flows.domain.RunEvent;
import com.conxist.flows.domain.RunStatus;
import com.conxist.platform.WorkspaceScope;
import com.conxist.runs.AgentRuns;

/** What the flow runner works with, in memory, for its tests. */
final class FlowRunFakes {

    static final UUID WORKSPACE = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    static final UUID SOURCE = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    static final UUID LIVE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    static final UUID REPOS = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    static final UUID READER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID WRITER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    static final UUID JOINER = UUID.fromString("00000000-0000-0000-0000-0000000000a3");
    static final Instant NOW = Instant.parse("2026-12-08T10:42:00Z");

    private FlowRunFakes() {
    }

    static final class Agents implements AgentRuns {

        final List<UUID> workspacesSeen = new CopyOnWriteArrayList<>();

        final Map<UUID, String> names = Map.of(READER, "Reader", WRITER, "Writer", JOINER, "Joiner");
        final List<String> handed = new CopyOnWriteArrayList<>();
        volatile UUID failing;
        volatile List<String> leftOut = List.of();
        volatile Consumer<UUID> beforeAnswer = agentId -> {
        };

        @Override
        public Result run(UUID agentId, String title, String text, Consumer<Step> onStep) {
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

    static final class Library implements MeetingLibrary {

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

    static final class Live implements LiveMeetings {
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

    /** One GitHub connection, {@link #REPOS}, reading acme/web-app: one open pull request, and two commits on main. */
    static final class Repos implements LiveRepositories {

        volatile boolean noOpenPull;

        @Override
        public Set<UUID> connections(UUID workspaceId) {
            return Set.of(REPOS);
        }

        @Override
        public Optional<Item> newestPullRequest(UUID connectionId, String repository) {
            return REPOS.equals(connectionId) && "acme/web-app".equals(repository) && !noOpenPull
                    ? Optional.of(new Item("pull:142", "Pull request #142", "Pull request #142: Add CSV export"))
                    : Optional.empty();
        }

        @Override
        public Optional<Item> newestCommits(UUID connectionId, String repository, String branch) {
            return REPOS.equals(connectionId) && "acme/web-app".equals(repository) && "main".equals(branch)
                    ? Optional.of(new Item("commits:1f3a9c2", "Commits on main up to 1f3a9c2", "Commit 1f3a9c2 · sam"))
                    : Optional.empty();
        }

        @Override
        public Optional<String> text(UUID connectionId, String repository, String itemId) {
            return REPOS.equals(connectionId) && "pull:141".equals(itemId)
                    ? Optional.of("Pull request #141: Fix totals") : Optional.empty();
        }
    }

    static final class NoFolders implements StoredFileLabels {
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

    static final class Files implements FolderFiles {

        final List<String> saved = new CopyOnWriteArrayList<>();
        final List<String> taken = new ArrayList<>();
        /** Folders on this computer that can be reached; none unless a test says so. */
        final java.util.Set<String> reachable;

        Files() {
            this(java.util.Set.of());
        }

        Files(java.util.Set<String> reachable) {
            this.reachable = reachable;
        }

        @Override
        public String putOnComputer(String folder, String name, byte[] content, boolean replace) {
            if (!reachable.contains(folder)) {
                throw new com.conxist.platform.RuleViolation("storage.computer-folder-gone", "gone");
            }
            saved.add("computer:" + folder + name + "=" + new String(content, java.nio.charset.StandardCharsets.UTF_8));
            return folder + name;
        }

        @Override
        public boolean takenOnComputer(String folder, String name) {
            return taken.contains(folder + name);
        }

        @Override
        public boolean reachableOnComputer(String folder) {
            return reachable.contains(folder);
        }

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

    /** Keeps runs and their gate checks in memory, as the adapters would in PostgreSQL. */
    static final class Runs implements FlowRunRepository, GateChecks {

        final Map<UUID, Map<String, BoxRun>> boxes = new ConcurrentHashMap<>();
        final Map<UUID, List<RunEvent>> events = new ConcurrentHashMap<>();
        final Map<UUID, RunStatus> ended = new ConcurrentHashMap<>();
        final Map<UUID, String> ranOn = new ConcurrentHashMap<>();
        final Map<UUID, CountDownLatch> endings = new ConcurrentHashMap<>();
        final Map<UUID, FlowRun> kept = new ConcurrentHashMap<>();
        /** Runs waiting at a gate, and when they started to. */
        final Map<UUID, Instant> parked = new ConcurrentHashMap<>();
        final Map<UUID, Map<String, GateCheck>> gates = new ConcurrentHashMap<>();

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
            kept.computeIfPresent(runId, (id, run) -> new FlowRun(id, run.workspaceId(), run.flowId(), run.status(),
                    run.startedBy(), run.startedAt(), run.endedAt(), run.graph(), run.labels(), text));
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
        public Optional<RunStatus> busy(UUID workspaceId, UUID flowId) {
            return Optional.empty();
        }

        @Override
        public List<UUID> runningIds() {
            return kept.keySet().stream().filter(id -> !ended.containsKey(id) && !parked.containsKey(id)).toList();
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
                    || box.state() == BoxState.RUNNING || box.state() == BoxState.ASKING ? box.notRun() : box);
            ended.put(runId, RunStatus.STOPPED);
            return true;
        }

        @Override
        public void park(UUID runId, Instant at) {
            parked.put(runId, at);
        }

        @Override
        public boolean wake(UUID runId, Instant at) {
            return parked.remove(runId) != null;
        }

        @Override
        public void ask(UUID runId, UUID workspaceId, String boxId, Instant at, Instant until) {
            gates.computeIfAbsent(runId, id -> new ConcurrentHashMap<>())
                    .put(boxId, new GateCheck(boxId, at, until, null, null, null, null));
        }

        @Override
        public synchronized boolean decide(UUID workspaceId, UUID runId, String boxId, GateCheck.Decision decision,
                String answer, String reason, Instant at) {
            GateCheck gate = gates.getOrDefault(runId, Map.of()).get(boxId);
            boolean person = decision == GateCheck.Decision.APPROVED || decision == GateCheck.Decision.REJECTED;
            if (gate == null || !gate.pending() || person && !gate.waitsUntil().isAfter(at)) {
                return false;
            }
            gates.get(runId).put(boxId, new GateCheck(boxId, gate.askedAt(), gate.waitsUntil(), decision, answer,
                    reason, at));
            return true;
        }

        @Override
        public synchronized void cancelPending(UUID runId, Instant at) {
            Map<String, GateCheck> asked = gates.get(runId);
            if (asked != null) {
                asked.replaceAll((boxId, gate) -> gate.pending() ? new GateCheck(boxId, gate.askedAt(),
                        gate.waitsUntil(), GateCheck.Decision.CANCELLED, null, null, at) : gate);
            }
        }

        /** A person's answer, as {@link #decide} takes it from the app. */
        boolean decide(UUID runId, String boxId, GateCheck.Decision decision, String answer, String reason,
                Instant at) {
            return decide(kept.get(runId).workspaceId(), runId, boxId, decision, answer, reason, at);
        }

        @Override
        public List<GateCheck> of(UUID runId) {
            return List.copyOf(gates.getOrDefault(runId, Map.of()).values());
        }

        @Override
        public List<AskingGate> asking(UUID workspaceId, Instant now) {
            return List.of();
        }

        @Override
        public List<AskingGate> answeredOrExpired(Instant now) {
            return List.of();
        }

        GateCheck gate(FlowRun run, String boxId) {
            return gates.get(run.id()).get(boxId);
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
