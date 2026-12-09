package com.conxist.flows.application;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.agents.AgentCards.AgentCard;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.BoxState;
import com.conxist.flows.domain.CutShort;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowRun;
import com.conxist.flows.domain.FlowVersion;
import com.conxist.flows.domain.RunEvent;
import com.conxist.flows.domain.RunStatus;
import com.conxist.platform.Conflict;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;

/**
 * Run now, the flow's runs, and one run with its log (ADR 0054). A flow runs only when nothing needs attention, one run
 * at a time; runs are kept 90 days.
 */
public final class RunFlows {

    /** How long runs are kept. */
    public static final Duration KEPT = Duration.ofDays(90);
    /** The most runs the Runs tab lists. */
    public static final int MAX_LISTED = 50;

    private final FlowBook book;
    private final FlowRunRepository runs;
    private final FlowRunner runner;

    public RunFlows(FlowBook book, FlowRunRepository runs, FlowRunner runner) {
        this.book = book;
        this.runs = runs;
        this.runner = runner;
    }

    /**
     * Starts a run on each source's newest item: of the live version (ADR 0058), or of the draft as it is saved now, to
     * try changes before they are published. A flow never published runs only its draft.
     */
    public RunView start(UUID flowId, boolean draft) {
        UUID workspaceId = book.workspaceId();
        Flow saved = book.load(flowId);
        Integer version = null;
        Flow flow = saved;
        if (!draft) {
            FlowVersion live = book.versions().live(workspaceId, flowId).orElseThrow(() -> new RuleViolation(
                    "flow-run.not-published", "Publish this flow, or run its draft."));
            version = live.number();
            flow = new Flow(saved.id(), saved.workspaceId(), saved.name(), saved.description(), live.graph(),
                    saved.revision(), saved.createdAt(), saved.updatedAt());
        }
        if (flow.draft().boxes().isEmpty()) {
            throw new RuleViolation("flow-run.empty", "Add a source and an agent before you run this flow.");
        }
        if (!FlowBook.problems(flow, book.uses(List.of(flow))).isEmpty()) {
            // The page lists the draft's problems; a live version's own come up only here, so they are named apart.
            throw version == null
                    ? new RuleViolation("flow-run.needs-attention", "Fix what this flow lists before you run it.")
                    : new RuleViolation("flow-run.live-needs-attention", "Something v" + version
                            + " uses is no longer there. Publish a fixed draft, or run the draft.");
        }
        if (flow.draft().boxes().stream().anyMatch(box -> box.kind() == BoxKind.GATE)) {
            throw new RuleViolation("flow-run.has-gate", "A flow with a person's check can't run yet.");
        }
        if (runs.running(workspaceId, flowId)) {
            throw new Conflict("flow-run.already-running", "This flow is running already. Wait for it to end.");
        }
        Instant now = book.clock().instant();
        runs.deleteStartedBefore(workspaceId, now.minus(KEPT));
        Map<UUID, AgentCard> agents = book.uses(List.of(flow)).agents();
        Map<String, String> labels = new LinkedHashMap<>();
        for (Box box : flow.draft().boxes()) {
            if (box.kind() == BoxKind.AGENT && agents.containsKey(box.agent().agentId())) {
                labels.put(box.id(), agents.get(box.agent().agentId()).name() + " v" + box.agent().version());
            }
        }
        FlowRun run = new FlowRun(UUID.randomUUID(), workspaceId, flowId, RunStatus.RUNNING, FlowRun.BY_HAND, now,
                null, flow.draft(), labels, null, version);
        List<BoxRun> boxes = flow.draft().boxes().stream().map(box -> BoxRun.waiting(box.id())).toList();
        book.inTransaction(() -> {
            runs.insert(run, boxes);
            return null;
        });
        runner.start(run, flow.name());
        return view(run, boxes, List.of());
    }

    /**
     * Continues a run that a restart cut short (ADR 0056), on the drawing it ran: the boxes that finished keep what
     * they gave, and the rest run from their beginning.
     */
    public RunView carryOn(UUID flowId, UUID runId) {
        UUID workspaceId = book.workspaceId();
        Flow flow = book.load(flowId);
        FlowRun run = load(flowId, runId);
        List<RunEvent> log = runs.events(runId, 0);
        if (!CutShort.of(run.status(), log)) {
            throw new RuleViolation("flow-run.not-cut-short", "Only a run that stopped when ConXist restarted can go on.");
        }
        if (run.startedAt().isBefore(book.clock().instant().minus(KEPT))) {
            throw new RuleViolation("flow-run.too-old", "This run is too old to go on. Run the flow again.");
        }
        if (runner.running(runId) || runs.running(workspaceId, flowId)) {
            throw new Conflict("flow-run.already-running", "This flow is running already. Wait for it to end.");
        }
        List<BoxRun> before = runs.boxes(runId);
        // Only one request reopens a STOPPED run; a second Continue gets a conflict here.
        book.inTransaction(() -> {
            runs.reopen(workspaceId, runId);
            return null;
        });
        FlowRun reopened = run.reopened();
        runner.resume(reopened, flow.name(), before, log);
        return read(flowId, runId, 0);
    }

    /** Asks a running run to stop: no new box starts, and those running finish. */
    public void stop(UUID flowId, UUID runId) {
        FlowRun run = load(flowId, runId);
        if (run.status() != RunStatus.RUNNING || !runner.stop(runId)) {
            throw new Conflict("flow-run.not-running", "This run has ended already.");
        }
    }

    /** The flow's runs, newest first. */
    public List<RunSummary> list(UUID flowId) {
        book.load(flowId);
        return runs.list(book.workspaceId(), flowId, MAX_LISTED).stream()
                .map(run -> summary(run, runs.boxes(run.id()))).toList();
    }

    /** One run with its boxes and the log lines after {@code afterSeq} (0 for all), so the app can follow it live. */
    public RunView read(UUID flowId, UUID runId, int afterSeq) {
        FlowRun run = load(flowId, runId);
        return view(run, runs.boxes(runId), runs.events(runId, Math.max(0, afterSeq)));
    }

    /** What one box of a run gave the next: customer data, shown to the person only. */
    public String answer(UUID flowId, UUID runId, String boxId) {
        load(flowId, runId);
        return runs.boxes(runId).stream().filter(box -> box.boxId().equals(boxId) && box.answer() != null)
                .map(BoxRun::answer).findFirst()
                .orElseThrow(() -> new NotFound("flow-run.no-answer-kept", "This box gave nothing to show."));
    }

    private FlowRun load(UUID flowId, UUID runId) {
        return runs.find(book.workspaceId(), flowId, runId)
                .orElseThrow(() -> new NotFound("flow-run.not-found", "This run is no longer kept."));
    }

    private static RunView view(FlowRun run, List<BoxRun> boxes, List<RunEvent> events) {
        return new RunView(summary(run, boxes), run.graph(), run.labels(), boxes.stream()
                .map(box -> new BoxView(box.boxId(), box.state(), box.startedAt(), box.endedAt(), box.failure(),
                        box.message(), box.toolCalls(), box.answer() != null))
                .toList(), events);
    }

    private static RunSummary summary(FlowRun run, List<BoxRun> boxes) {
        return new RunSummary(run.id(), run.status(), run.startedBy(), run.startedAt(), run.endedAt(), run.ranOn(),
                run.version(),
                (int) boxes.stream().filter(box -> box.state() == BoxState.DONE).count(),
                (int) boxes.stream().filter(box -> box.state() == BoxState.FAILED).count(), boxes.size());
    }

    /**
     * @param ranOn   what the run ran on, such as the newest meeting's title; null until a source read it
     * @param version the flow version it ran; null for the draft (ADR 0058)
     */
    public record RunSummary(UUID id, RunStatus status, String startedBy, Instant startedAt, Instant endedAt,
            String ranOn, Integer version, int done, int failed, int boxes) {
    }

    /** @param answered whether the box kept something it gave, which {@link #answer} returns */
    public record BoxView(String boxId, BoxState state, Instant startedAt, Instant endedAt, String failure,
            String message, int toolCalls, boolean answered) {
    }

    public record RunView(RunSummary run, com.conxist.flows.domain.FlowGraph graph, Map<String, String> labels,
            List<BoxView> boxes, List<RunEvent> events) {
    }
}
