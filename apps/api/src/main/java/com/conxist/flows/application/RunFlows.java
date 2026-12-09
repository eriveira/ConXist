package com.conxist.flows.application;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import com.conxist.agents.AgentCards.AgentCard;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.BoxState;
import com.conxist.flows.domain.CutShort;
import com.conxist.flows.domain.Flow;
import com.conxist.flows.domain.FlowRun;
import com.conxist.flows.domain.FlowVersion;
import com.conxist.flows.domain.GateCheck;
import com.conxist.flows.domain.RunPlan;
import com.conxist.flows.domain.RunEvent;
import com.conxist.flows.domain.RunStatus;
import com.conxist.platform.Conflict;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.platform.WorkspaceScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Run now, the flow's runs, and one run with its log (ADR 0054). A flow runs only when nothing needs attention, one run
 * at a time, a run waiting at a gate included; runs are kept 90 days. A person answers a gate here (ADR 0059).
 */
public final class RunFlows {

    private static final Logger log = LoggerFactory.getLogger(RunFlows.class);

    /** How long runs are kept. */
    public static final Duration KEPT = Duration.ofDays(90);
    /** The most runs the Runs tab lists. */
    public static final int MAX_LISTED = 50;

    private final FlowBook book;
    private final FlowRunRepository runs;
    private final GateChecks gates;
    private final FlowRunner runner;

    public RunFlows(FlowBook book, FlowRunRepository runs, GateChecks gates, FlowRunner runner) {
        this.book = book;
        this.runs = runs;
        this.gates = gates;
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
        Optional<RunStatus> busy = runs.busy(workspaceId, flowId);
        if (busy.isPresent()) {
            throw busy.get() == RunStatus.WAITING ? waitingForApproval() : alreadyRunning();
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
        return view(run, boxes, List.of(), List.of());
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
        if (runner.running(runId) || runs.busy(workspaceId, flowId).isPresent()) {
            throw alreadyRunning();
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

    /** Asks a running or waiting run to stop: no new box starts, those running finish, and gates stop asking. */
    public void stop(UUID flowId, UUID runId) {
        Flow flow = book.load(flowId);
        FlowRun run = load(flowId, runId);
        if (!goesOn(run) || !runner.stop(run, flow.name())) {
            throw new Conflict("flow-run.not-running", "This run has ended already.");
        }
    }

    /**
     * A person answers a gate asking (ADR 0059): approves what came in, approves their edit of it, or rejects it, with
     * a reason if they like. Anyone in the workspace may answer until sign-in comes. The run then goes on from the gate.
     */
    public void decide(UUID flowId, UUID runId, String boxId, GateAnswer answer) {
        Flow flow = book.load(flowId);
        FlowRun run = load(flowId, runId);
        Box gate = gateBox(run, boxId);
        String original = cameIn(run, gate.id());
        String edited = null;
        String reason = null;
        if (answer.approve()) {
            if (answer.text() != null && !answer.text().equals(original)) {
                if (answer.text().isBlank()) {
                    throw new RuleViolation("flow-gate.answer-empty", "Write the answer to pass on, or approve it as it is.");
                }
                if (answer.text().length() > GateCheck.MAX_ANSWER_LENGTH) {
                    throw new RuleViolation("flow-gate.answer-too-long", "An edited answer can have up to "
                            + String.format(Locale.ROOT, "%,d", GateCheck.MAX_ANSWER_LENGTH) + " characters.");
                }
                edited = answer.text();
            }
        } else if (answer.reason() != null && !answer.reason().isBlank()) {
            reason = answer.reason().strip();
            if (reason.length() > GateCheck.MAX_REASON_LENGTH) {
                throw new RuleViolation("flow-gate.reason-too-long",
                        "Give a reason of up to " + GateCheck.MAX_REASON_LENGTH + " characters.");
            }
        }
        GateCheck.Decision decision = answer.approve() ? GateCheck.Decision.APPROVED : GateCheck.Decision.REJECTED;
        Instant now = book.clock().instant();
        String edit = edited;
        String why = reason;
        // Taken only while the gate asks, in time, in a run that goes on and is not stopping (GateChecks.decide).
        if (!runner.answer(runId, () -> gates.decide(run.workspaceId(), runId, gate.id(), decision, edit, why, now))) {
            boolean late = gates.of(runId).stream().anyMatch(one -> one.boxId().equals(gate.id()) && one.pending()
                    && !one.waitsUntil().isAfter(now));
            throw late ? new Conflict("flow-gate.expired", "No one answered this check in time, so its run stopped.")
                    : new Conflict("flow-gate.answered", "This check was answered already, or its run ended.");
        }
        runner.goOn(run, flow.name());
    }

    /** A gate of a run, with what came into it, for the person who checks it. */
    public GateView gate(UUID flowId, UUID runId, String boxId) {
        FlowRun run = load(flowId, runId);
        Box gate = gateBox(run, boxId);
        GateCheck check = gates.of(runId).stream().filter(one -> one.boxId().equals(gate.id())).findFirst()
                .orElseThrow(() -> new NotFound("flow-gate.not-asked", "This gate has not asked anyone yet."));
        return new GateView(gate.id(), gate.gate().name(), gate.gate().lookFor(), check.askedAt(), check.waitsUntil(),
                check.decision(), check.decidedAt(), cameIn(run, gate.id()), check.answer(), check.reason());
    }

    /** The workspace's gates asking a person, oldest first: the Waiting for approval list (ADR 0059). */
    public List<Waiting> waiting() {
        UUID workspaceId = book.workspaceId();
        Map<UUID, String> names = new LinkedHashMap<>();
        Map<UUID, Optional<FlowRun>> kept = new LinkedHashMap<>();
        return gates.asking(workspaceId, book.clock().instant()).stream().flatMap(one -> {
            Optional<FlowRun> run = kept.computeIfAbsent(one.runId(),
                    id -> runs.find(workspaceId, one.flowId(), id));
            Box gate = run.flatMap(found -> found.graph().boxes().stream()
                    .filter(box -> box.id().equals(one.boxId()) && box.kind() == BoxKind.GATE).findFirst())
                    .orElse(null);
            if (gate == null) {
                return Stream.empty();
            }
            String flowName = names.computeIfAbsent(one.flowId(), id -> book.flows().find(workspaceId, id)
                    .map(Flow::name).orElse(""));
            return Stream.of(new Waiting(one.flowId(), flowName, one.runId(), run.get().version(),
                    run.get().ranOn(), gate.id(), gate.gate().name(), one.askedAt(), one.waitsUntil()));
        }).toList();
    }

    /**
     * Marks the gates whose time ran out, in every workspace, and lets each run with a gate answered go on, as its
     * workspace: what a clock calls once a minute. Also picks up a run whose answer a restart kept from going on.
     */
    public int goOnAnswered() {
        Map<UUID, GateChecks.AskingGate> byRun = new LinkedHashMap<>();
        gates.answeredOrExpired(book.clock().instant()).forEach(one -> byRun.putIfAbsent(one.runId(), one));
        int picked = 0;
        for (GateChecks.AskingGate one : byRun.values()) {
            try {
                picked += WorkspaceScope.run(one.workspaceId(), () -> runs.find(one.workspaceId(), one.flowId(),
                        one.runId()).flatMap(run -> book.flows().find(one.workspaceId(), one.flowId())
                        .map(flow -> runner.goOn(run, flow.name()) ? 1 : 0)).orElse(0));
            } catch (RuntimeException broken) {
                // One run that can't go on keeps no other from going on; the next tick tries it again.
                log.warn("Workspace {}: flow run {} could not go on from its gate: {}", one.workspaceId(), one.runId(),
                        broken.getClass().getSimpleName());
            }
        }
        return picked;
    }

    /** The flow's runs, newest first. */
    public List<RunSummary> list(UUID flowId) {
        book.load(flowId);
        return runs.list(book.workspaceId(), flowId, MAX_LISTED).stream()
                .map(run -> summary(run, runs.boxes(run.id()), gates.of(run.id()))).toList();
    }

    /** One run with its boxes and the log lines after {@code afterSeq} (0 for all), so the app can follow it live. */
    public RunView read(UUID flowId, UUID runId, int afterSeq) {
        FlowRun run = load(flowId, runId);
        return view(run, runs.boxes(runId), gates.of(runId), runs.events(runId, Math.max(0, afterSeq)));
    }

    /** What one box of a run gave the next: customer data, shown to the person only. */
    public String answer(UUID flowId, UUID runId, String boxId) {
        load(flowId, runId);
        return runs.boxes(runId).stream().filter(box -> box.boxId().equals(boxId) && box.answer() != null)
                .map(BoxRun::answer).findFirst()
                .orElseThrow(() -> new NotFound("flow-run.no-answer-kept", "This box gave nothing to show."));
    }

    private static boolean goesOn(FlowRun run) {
        return run.status() == RunStatus.RUNNING || run.status() == RunStatus.WAITING;
    }

    private static Box gateBox(FlowRun run, String boxId) {
        return run.graph().boxes().stream().filter(box -> box.id().equals(boxId) && box.kind() == BoxKind.GATE)
                .findFirst().orElseThrow(() -> new NotFound("flow-gate.not-found", "This run has no such gate."));
    }

    /** What came into a gate: the answer the box before it kept. A gate has one line in, never from a source. */
    private String cameIn(FlowRun run, String gateId) {
        List<String> inputs = new RunPlan(run.graph()).inputs(gateId);
        return inputs.isEmpty() ? null : runs.boxes(run.id()).stream()
                .filter(box -> box.boxId().equals(inputs.get(0)) && box.answer() != null).map(BoxRun::answer)
                .findFirst().orElse(null);
    }

    private static Conflict alreadyRunning() {
        return new Conflict("flow-run.already-running", "This flow is running already. Wait for it to end.");
    }

    private static Conflict waitingForApproval() {
        return new Conflict("flow-run.waiting",
                "This flow is waiting for approval. Answer it, or stop that run, before you run the flow again.");
    }

    private FlowRun load(UUID flowId, UUID runId) {
        return runs.find(book.workspaceId(), flowId, runId)
                .orElseThrow(() -> new NotFound("flow-run.not-found", "This run is no longer kept."));
    }

    private static RunView view(FlowRun run, List<BoxRun> boxes, List<GateCheck> gates, List<RunEvent> events) {
        return new RunView(summary(run, boxes, gates), run.graph(), run.labels(), boxes.stream()
                .map(box -> new BoxView(box.boxId(), box.state(), box.startedAt(), box.endedAt(), box.failure(),
                        box.message(), box.toolCalls(), box.answer() != null))
                .toList(), gates.stream().map(gate -> new GateState(gate.boxId(), gate.askedAt(), gate.waitsUntil(),
                        gate.decision(), gate.edited(), gate.decidedAt())).toList(), events);
    }

    private static RunSummary summary(FlowRun run, List<BoxRun> boxes, List<GateCheck> gates) {
        return new RunSummary(run.id(), run.status(), run.startedBy(), run.startedAt(), run.endedAt(), run.ranOn(),
                run.version(),
                (int) boxes.stream().filter(box -> box.state() == BoxState.DONE).count(),
                (int) boxes.stream().filter(box -> box.state() == BoxState.FAILED).count(), boxes.size(),
                run.waitedMillis(), GateOutcome.of(gates));
    }

    /**
     * @param ranOn   what the run ran on, such as the newest meeting's title; null until a source read it
     * @param version the flow version it ran; null for the draft (ADR 0058)
     */
    public record RunSummary(UUID id, RunStatus status, String startedBy, Instant startedAt, Instant endedAt,
            String ranOn, Integer version, int done, int failed, int boxes, long waitedMillis, GateOutcome gates) {
    }

    /** How a run's gates went, for the Runs list: the one that says most; null when no gate asked. */
    public enum GateOutcome {
        ASKING, EXPIRED, REJECTED, APPROVED_EDITED, APPROVED;

        static GateOutcome of(List<GateCheck> gates) {
            GateOutcome said = null;
            for (GateCheck gate : gates) {
                GateOutcome one = gate.decision() == null ? ASKING
                        : switch (gate.decision()) {
                            case EXPIRED -> EXPIRED;
                            case REJECTED -> REJECTED;
                            case APPROVED -> gate.edited() ? APPROVED_EDITED : APPROVED;
                            case CANCELLED -> null;
                        };
                if (one != null && (said == null || one.ordinal() < said.ordinal())) {
                    said = one;
                }
            }
            return said;
        }
    }

    /** What a person answers a gate with: approve (with their edit of the text, if any) or reject (with a reason). */
    public record GateAnswer(boolean approve, String text, String reason) {
    }

    /** A gate of a run on the canvas: when it asked, until when, and how it was answered. No customer data. */
    public record GateState(String boxId, Instant askedAt, Instant waitsUntil, GateCheck.Decision decision,
            boolean edited, Instant decidedAt) {
    }

    /**
     * A gate for the person who checks it.
     *
     * @param text   what came into it (customer data)
     * @param answer the person's edit, when they approved one
     * @param reason why they rejected it, when they said
     */
    public record GateView(String boxId, String name, String lookFor, Instant askedAt, Instant waitsUntil,
            GateCheck.Decision decision, Instant decidedAt, String text, String answer, String reason) {
    }

    /** A gate asking a person, in the Waiting for approval list. */
    public record Waiting(UUID flowId, String flowName, UUID runId, Integer version, String ranOn, String boxId,
            String gateName, Instant askedAt, Instant waitsUntil) {
    }

    /** @param answered whether the box kept something it gave, which {@link #answer} returns */
    public record BoxView(String boxId, BoxState state, Instant startedAt, Instant endedAt, String failure,
            String message, int toolCalls, boolean answered) {
    }

    public record RunView(RunSummary run, com.conxist.flows.domain.FlowGraph graph, Map<String, String> labels,
            List<BoxView> boxes, List<GateState> gates, List<RunEvent> events) {
    }
}
