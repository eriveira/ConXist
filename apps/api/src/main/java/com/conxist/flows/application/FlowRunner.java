package com.conxist.flows.application;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import com.conxist.capture.MeetingLibrary;
import com.conxist.connectors.FolderFiles;
import com.conxist.connectors.LiveMeetings;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.BoxState;
import com.conxist.flows.domain.FlowRun;
import com.conxist.flows.domain.RunEvent;
import com.conxist.flows.domain.RunPlan;
import com.conxist.flows.domain.RunStatus;
import com.conxist.flows.domain.SaveName;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.SourceSettings;
import com.conxist.platform.Conflict;
import com.conxist.platform.RuleViolation;
import com.conxist.platform.WorkspaceScope;
import com.conxist.runs.AgentRuns;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs a flow after the request that started it (ADR 0054): a source reads its newest item, a box starts once every
 * box into it is done, boxes ready together run at the same time, and a box after one that failed does not run. Each
 * step is written down as it happens, so the app can show it live and the run outlives the page. Every box runs as the
 * workspace that started it ({@link WorkspaceScope}). Nothing a source or a model gave is logged here.
 */
public final class FlowRunner {

    private static final Logger log = LoggerFactory.getLogger(FlowRunner.class);

    private final FlowRunRepository runs;
    private final AgentRuns agents;
    private final MeetingLibrary library;
    private final LiveMeetings live;
    private final StoredFileLabels folders;
    private final FolderFiles files;
    private final Executor executor;
    private final Clock clock;
    private final Map<UUID, Execution> active = new ConcurrentHashMap<>();

    public FlowRunner(FlowRunRepository runs, AgentRuns agents, MeetingLibrary library, LiveMeetings live,
            StoredFileLabels folders, FolderFiles files, Executor executor, Clock clock) {
        this.runs = runs;
        this.agents = agents;
        this.library = library;
        this.live = live;
        this.folders = folders;
        this.files = files;
        this.executor = executor;
        this.clock = clock;
    }

    /** Starts a run already kept with every box WAITING; returns at once. */
    void start(FlowRun run, String flowName) {
        Execution execution = new Execution(run, flowName);
        active.put(run.id(), execution);
        executor.execute(() -> WorkspaceScope.run(run.workspaceId(), () -> execution.safely(execution::begin)));
    }

    /**
     * Continues a run cut short by a restart (ADR 0055), already set RUNNING again: finished boxes keep what they gave
     * and don't run again; boxes that had not finished start from their beginning once what they need is there. A
     * source a box still needs reads the same item it read before.
     */
    void resume(FlowRun run, String flowName, List<BoxRun> before, List<RunEvent> log) {
        Execution execution = new Execution(run, flowName, before, log);
        if (active.putIfAbsent(run.id(), execution) != null) {
            throw new Conflict("flow-run.already-running", "This flow is running already. Wait for it to end.");
        }
        executor.execute(() -> WorkspaceScope.run(run.workspaceId(), () -> execution.safely(execution::carryOn)));
    }

    /**
     * At startup, every run still RUNNING that this ConXist did not start was cut short by a restart: its log says
     * which boxes were running, and it becomes STOPPED, so a person can continue it. Returns how many.
     */
    public int markCutShort() {
        int cut = 0;
        for (UUID runId : runs.runningIds()) {
            if (active.containsKey(runId)) {
                continue;
            }
            List<String> wasRunning = runs.boxes(runId).stream().filter(box -> box.state() == BoxState.RUNNING)
                    .map(BoxRun::boxId).toList();
            if (runs.stopRunning(runId, clock.instant())) {
                int seq = runs.events(runId, 0).stream().mapToInt(RunEvent::seq).max().orElse(0) + 1;
                runs.addEvent(runId, new RunEvent(seq, clock.instant(), null, RunEvent.Kind.RUN_CUT_SHORT,
                        Map.of("running", wasRunning)));
                cut++;
            }
        }
        return cut;
    }

    /** Whether this ConXist is running the run now. */
    boolean running(UUID runId) {
        return active.containsKey(runId);
    }

    /** Asks a run to stop: no new box starts, and boxes running finish. False when it is not running here. */
    boolean stop(UUID runId) {
        Execution execution = active.get(runId);
        if (execution == null) {
            return false;
        }
        execution.stop();
        return true;
    }

    /** What a box gives the boxes after it. */
    private record Given(String title, String text) {
    }

    private final class Execution {

        private final FlowRun run;
        private final String flowName;
        private final RunPlan plan;
        private final Map<String, Box> boxes;
        private final Map<String, BoxState> states = new LinkedHashMap<>();
        private final Map<String, Given> given = new ConcurrentHashMap<>();
        /** Which item each source box read, for a run that continues: its SOURCE_READ details. */
        private final Map<String, Map<String, Object>> read = new ConcurrentHashMap<>();
        private final AtomicInteger seq = new AtomicInteger();
        private int running;
        private boolean stopping;
        private boolean ended;
        private volatile String ranOn;

        Execution(FlowRun run, String flowName) {
            this.run = run;
            this.flowName = flowName;
            this.plan = new RunPlan(run.graph());
            this.boxes = run.graph().boxes().stream()
                    .collect(Collectors.toMap(Box::id, box -> box, (a, b) -> a, LinkedHashMap::new));
            boxes.keySet().forEach(id -> states.put(id, BoxState.WAITING));
        }

        /** A run that continues: what finished stays finished, the rest waits again. */
        Execution(FlowRun run, String flowName, List<BoxRun> before, List<RunEvent> log) {
            this(run, flowName);
            this.ranOn = run.ranOn();
            seq.set(log.stream().mapToInt(RunEvent::seq).max().orElse(0));
            log.stream().filter(event -> event.kind() == RunEvent.Kind.SOURCE_READ && event.boxId() != null)
                    .forEach(event -> read.put(event.boxId(), event.detail()));
            for (BoxRun box : before) {
                if (!boxes.containsKey(box.boxId())) {
                    continue;
                }
                boolean saved = log.stream().anyMatch(event ->
                        event.kind() == RunEvent.Kind.FILE_SAVED && box.boxId().equals(event.boxId()));
                if (box.state() == BoxState.DONE || box.state() == BoxState.FAILED) {
                    states.put(box.boxId(), box.state());
                    if (box.answer() != null) {
                        given.put(box.boxId(), new Given(ranOn, box.answer()));
                    }
                } else if (saved) {
                    // A Save box that wrote its file before the restart is not run again: it would write a second one.
                    states.put(box.boxId(), BoxState.DONE);
                    runs.saveBox(run.id(), new BoxRun(box.boxId(), BoxState.DONE, box.startedAt(), box.startedAt(),
                            null, null, null, 0));
                }
            }
            // What a failure kept from running stays as it was; the rest waits again.
            for (Optional<RunPlan.Blocked> one = plan.blocked(states); one.isPresent(); one = plan.blocked(states)) {
                states.put(one.get().boxId(), BoxState.NOT_RUN);
            }
            states.forEach((id, state) -> {
                if (state == BoxState.WAITING) {
                    runs.saveBox(run.id(), BoxRun.waiting(id));
                }
            });
        }

        void carryOn() {
            List<String> from;
            synchronized (this) {
                from = plan.ready(states);
            }
            event(null, RunEvent.Kind.RUN_CONTINUED, Map.of("by", FlowRun.BY_HAND, "from", from));
            next();
        }

        /**
         * Runs a step; when keeping what it did fails, or the run was deleted with its flow or workspace, the run ends
         * here: nothing more starts, and nothing more is written for it.
         */
        void safely(Runnable step) {
            try {
                step.run();
            } catch (RuntimeException broken) {
                log.warn("Workspace {}: flow run {} ended early: {}", run.workspaceId(), run.id(),
                        broken.getClass().getSimpleName());
                abandon();
                if (!gone()) {
                    try {
                        runs.end(run.id(), RunStatus.FAILED, clock.instant());
                    } catch (RuntimeException ignored) {
                        // Marked STOPPED at the next start instead.
                    }
                }
            }
        }

        private void abandon() {
            synchronized (this) {
                ended = true;
                stopping = true;
            }
            active.remove(run.id());
        }

        /** Whether the run was deleted, with its flow or its workspace, since it started. */
        private boolean gone() {
            return runs.find(run.workspaceId(), run.flowId(), run.id()).isEmpty();
        }

        void begin() {
            event(null, RunEvent.Kind.RUN_STARTED, Map.of("by", run.startedBy()));
            next();
        }

        void stop() {
            synchronized (this) {
                if (stopping || ended) {
                    return;
                }
                stopping = true;
            }
            event(null, RunEvent.Kind.STOP_ASKED, Map.of());
            WorkspaceScope.run(run.workspaceId(), () -> safely(this::next));
        }

        /** Marks what can no longer run, starts what is ready, and ends the run when nothing is left to do. */
        private void next() {
            if (gone()) {
                abandon();
                return;
            }
            List<String> starting = new ArrayList<>();
            List<RunPlan.Blocked> blocked = new ArrayList<>();
            synchronized (this) {
                if (ended) {
                    return;
                }
                for (Optional<RunPlan.Blocked> one = plan.blocked(states); one.isPresent(); one = plan.blocked(states)) {
                    states.put(one.get().boxId(), BoxState.NOT_RUN);
                    blocked.add(one.get());
                }
                if (!stopping) {
                    starting.addAll(plan.ready(states));
                    starting.forEach(id -> states.put(id, BoxState.RUNNING));
                    running += starting.size();
                }
            }
            blocked.forEach(one -> {
                runs.saveBox(run.id(), BoxRun.waiting(one.boxId()).notRun());
                event(one.boxId(), RunEvent.Kind.BOX_NOT_RUN, Map.of("after", one.after()));
            });
            for (String id : starting) {
                runs.saveBox(run.id(), BoxRun.waiting(id).running(clock.instant()));
                event(id, RunEvent.Kind.BOX_STARTED,
                        Map.of("alongside", starting.stream().filter(other -> !other.equals(id)).toList()));
                executor.execute(() -> WorkspaceScope.run(run.workspaceId(), () -> safely(() -> work(id))));
            }
            if (starting.isEmpty()) {
                endIfIdle();
            }
        }

        private void work(String id) {
            if (gone()) {
                abandon();
                return;
            }
            Box box = boxes.get(id);
            BoxRun started = BoxRun.waiting(id).running(clock.instant());
            AtomicInteger calls = new AtomicInteger();
            try {
                Given out = switch (box.kind()) {
                    case SOURCE -> read(box);
                    case AGENT -> agent(box, calls);
                    case SAVE -> save(box);
                    case GATE -> throw new RuleViolation("flow-run.gate", "A person's check can't run yet.");
                };
                if (out != null) {
                    given.put(id, out);
                }
                // A source's text stays where it came from; only what an agent gave is kept with the run.
                String kept = out == null || box.kind() == BoxKind.SOURCE ? null : out.text();
                finish(id, started.done(clock.instant(), kept, calls.get()), null);
            } catch (RuleViolation refused) {
                finish(id, started.failed(clock.instant(), refused.code(), refused.getMessage(), calls.get()), refused);
            } catch (RuntimeException broken) {
                log.warn("Workspace {}: flow run {} box {} failed: {}", run.workspaceId(), run.id(), id,
                        broken.getClass().getSimpleName());
                finish(id, started.failed(clock.instant(), "flow-run.box-broke",
                        "Something went wrong in ConXist while this box ran.", calls.get()), broken);
            }
        }

        private void finish(String id, BoxRun box, RuntimeException failure) {
            runs.saveBox(run.id(), box);
            if (failure == null) {
                event(id, RunEvent.Kind.BOX_DONE, Map.of("millis", millis(box), "toolCalls", box.toolCalls()));
            } else {
                event(id, RunEvent.Kind.BOX_FAILED, Map.of("code", box.failure(), "message", box.message()));
            }
            List<Map.Entry<String, List<String>>> waiting = new ArrayList<>();
            synchronized (this) {
                states.put(id, box.state());
                running--;
                if (failure == null) {
                    for (String after : plan.outputs(id)) {
                        List<String> still = plan.waitingFor(after, states);
                        if (!still.isEmpty() && states.get(after) == BoxState.WAITING && !stopping) {
                            waiting.add(Map.entry(after, still));
                        }
                    }
                }
            }
            waiting.forEach(one -> event(one.getKey(), RunEvent.Kind.BOX_WAITING, Map.of("for", one.getValue())));
            next();
        }

        private void endIfIdle() {
            List<String> left = new ArrayList<>();
            RunStatus status;
            synchronized (this) {
                if (ended || running > 0) {
                    return;
                }
                ended = true;
                states.forEach((id, state) -> {
                    if (state == BoxState.WAITING) {
                        left.add(id);
                    }
                });
                left.forEach(id -> states.put(id, BoxState.NOT_RUN));
                status = stopping ? RunStatus.STOPPED
                        : states.containsValue(BoxState.FAILED) ? RunStatus.FAILED : RunStatus.DONE;
            }
            left.forEach(id -> {
                runs.saveBox(run.id(), BoxRun.waiting(id).notRun());
                event(id, RunEvent.Kind.BOX_NOT_RUN, stopping ? Map.of("stopped", true) : Map.of());
            });
            runs.end(run.id(), status, clock.instant());
            event(null, RunEvent.Kind.RUN_ENDED, Map.of("status", status.name()));
            active.remove(run.id());
            log.info("Workspace {}: flow run {} ended {}", run.workspaceId(), run.id(), status);
        }

        /** A source's newest item: a meeting it keeps, a live connection's newest recording, or a folder's newest file. */
        private Given read(Box box) {
            SourceSettings source = box.source();
            Given read;
            Map<String, Object> item;
            if (source.connectionId() != null) {
                LiveMeetings.Meeting meeting = live.newest(source.connectionId()).orElseThrow(FlowRunner::empty);
                read = new Given(meeting.title(), meeting.text());
                item = Map.of("item", meeting.id());
            } else {
                UUID sourceId = keptSource(source);
                MeetingLibrary.Entry newest = library.list(sourceId).stream().findFirst().orElseThrow(FlowRunner::empty);
                MeetingLibrary.Text text = library.read(sourceId, newest.id()).orElseThrow(FlowRunner::empty);
                read = new Given(text.title(), text.text());
                item = Map.of("item", newest.id().toString(), "sourceId", sourceId.toString());
            }
            if (read.text() == null || read.text().isBlank()) {
                throw new RuleViolation("flow-run.source-no-text", "The newest item in this source has no text yet.");
            }
            if (ranOn == null) {
                ranOn = read.title();
                runs.ranOn(run.id(), read.title());
            }
            Map<String, Object> detail = new LinkedHashMap<>(item);
            detail.put("characters", read.text().length());
            event(box.id(), RunEvent.Kind.SOURCE_READ, detail);
            return read;
        }

        /** The kept source a source box reads: its own, or the upload source of a folder agents may read now. */
        private UUID keptSource(SourceSettings source) {
            return source.sourceId() != null ? source.sourceId()
                    : Optional.ofNullable(folders.readingFolders(run.workspaceId(), List.of(source.folder()))
                            .get(source.folder())).filter(StoredFileLabels.ReadingFolder::reading)
                            .map(StoredFileLabels.ReadingFolder::sourceId)
                            .orElseThrow(() -> new RuleViolation("flow-run.folder-not-read",
                                    "Agents can't read this folder any more. Turn on \"Agents can read\" for it."));
        }

        /**
         * What a source box gave before a restart, read again with the same checks as the first read: the same item,
         * never the newest, so the boxes after it work on what the boxes before the restart worked on. The text was not
         * kept with the run; the read is written in the log again.
         */
        private Given reread(String boxId) {
            Box box = boxes.get(boxId);
            Map<String, Object> item = read.get(boxId);
            Object id = item == null ? null : item.get("item");
            if (box.kind() != BoxKind.SOURCE || !(id instanceof String itemId) || itemId.isBlank()) {
                throw cannotReread();
            }
            String text;
            if (box.source().connectionId() != null) {
                text = live.text(box.source().connectionId(), itemId).orElse(null);
            } else {
                UUID sourceId = keptSource(box.source());
                UUID documentId;
                try {
                    documentId = UUID.fromString(itemId);
                } catch (IllegalArgumentException malformed) {
                    throw cannotReread();
                }
                if (!sourceId.toString().equals(item.get("sourceId"))) {
                    // The folder now reads into another source: what this run read is not there any more.
                    throw itemGone();
                }
                text = library.read(sourceId, documentId).map(MeetingLibrary.Text::text).orElse(null);
            }
            if (text == null || text.isBlank()) {
                throw itemGone();
            }
            event(boxId, RunEvent.Kind.SOURCE_READ, Map.of("characters", text.length(), "again", true));
            return new Given(ranOn, text);
        }

        private Given agent(Box box, AtomicInteger calls) {
            Given in = input(box);
            AgentRuns.Result result = agents.run(box.agent().agentId(), box.agent().version(), in.title(), in.text(),
                    step -> {
                        if ("TOOL".equals(step.kind())) {
                            calls.incrementAndGet();
                            Map<String, Object> detail = new LinkedHashMap<>();
                            detail.put("name", step.name());
                            detail.put("ok", step.ok());
                            if (step.refused() != null) {
                                detail.put("refused", step.refused());
                            }
                            event(box.id(), RunEvent.Kind.TOOL_CALLED, detail);
                        }
                    });
            if (!result.leftOut().isEmpty()) {
                event(box.id(), RunEvent.Kind.TOOLS_LEFT_OUT, Map.of("tools", result.leftOut()));
            }
            if (result.requestsFound() > 0) {
                event(box.id(), RunEvent.Kind.REQUESTS_FOUND, Map.of("count", result.requestsFound()));
            }
            if (!result.answered()) {
                throw new RuleViolation("flow-run.no-answer." + result.outcome(), noAnswer(result.outcome()));
            }
            return new Given(in.title(), result.answer());
        }

        private Given save(Box box) {
            Given in = input(box);
            SaveSettings settings = box.save();
            LocalDateTime at = LocalDateTime.ofInstant(run.startedAt(), ZoneOffset.UTC);
            String name = SaveName.of(settings, at, flowName, ranOn);
            boolean replace = settings.ifTaken() == SaveSettings.IfTaken.REPLACE;
            if (!replace && files.taken(settings.folder(), name)) {
                name = SaveName.withTime(name, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
            }
            if (gone()) {
                throw new IllegalStateException("The run was deleted");
            }
            String path = files.put(settings.folder(), name, in.text().getBytes(StandardCharsets.UTF_8), replace);
            event(box.id(), RunEvent.Kind.FILE_SAVED, Map.of("path", path));
            return null;
        }

        /** What came into a box: one box's text as it is, or each box's text under its name. */
        private Given input(Box box) {
            List<String> inputs = plan.inputs(box.id());
            for (String from : inputs) {
                if (!given.containsKey(from)) {
                    // Read outside the map: a read can take a while, and other boxes write their answers meanwhile.
                    given.putIfAbsent(from, reread(from));
                }
            }
            if (inputs.size() == 1) {
                return given.get(inputs.get(0));
            }
            StringBuilder text = new StringBuilder();
            for (String from : inputs) {
                Given one = given.get(from);
                text.append("From ").append(run.labels().getOrDefault(from, "the box before")).append(":\n")
                        .append(one.text()).append("\n\n");
            }
            return new Given(ranOn, text.toString().strip());
        }

        private void event(String boxId, RunEvent.Kind kind, Map<String, Object> detail) {
            runs.addEvent(run.id(), new RunEvent(seq.incrementAndGet(), clock.instant(), boxId, kind, detail));
        }
    }

    private static long millis(BoxRun box) {
        return box.startedAt() == null || box.endedAt() == null ? 0
                : box.endedAt().toEpochMilli() - box.startedAt().toEpochMilli();
    }

    private static RuleViolation cannotReread() {
        return new RuleViolation("flow-run.cannot-reread",
                "ConXist doesn't know which item this run read. Run the flow again.");
    }

    private static RuleViolation itemGone() {
        return new RuleViolation("flow-run.source-item-gone",
                "What this run read before ConXist restarted is no longer there. Run the flow again.");
    }

    private static RuleViolation empty() {
        return new RuleViolation("flow-run.source-empty", "There is nothing in this source yet.");
    }

    private static String noAnswer(String outcome) {
        return switch (outcome) {
            case "DECLINED" -> "The agent declined to answer.";
            case "CUT_OFF" -> "The answer was longer than the model may write at once.";
            case "STEP_LIMIT" -> "The agent reached the workspace's step limit before it answered.";
            case "TOOL_LIMIT" -> "The agent reached the workspace's tool call limit before it answered.";
            case "TIME_LIMIT" -> "The agent reached the workspace's time limit before it answered.";
            default -> "The agent gave no answer.";
        };
    }
}
