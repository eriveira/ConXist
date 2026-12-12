package com.conxist.flows.application;

import static com.conxist.flows.application.FlowRunFakes.NOW;
import static com.conxist.flows.application.FlowRunFakes.READER;
import static com.conxist.flows.application.FlowRunFakes.SOURCE;
import static com.conxist.flows.application.FlowRunFakes.WORKSPACE;
import static com.conxist.flows.application.FlowRunFakes.WRITER;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.flows.domain.AgentStep;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.BoxState;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowRun;
import com.conxist.flows.domain.GateCheck;
import com.conxist.flows.domain.GateSettings;
import com.conxist.flows.domain.Line;
import com.conxist.flows.domain.RunEvent;
import com.conxist.flows.domain.RunStatus;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.SourceSettings;
import org.junit.jupiter.api.Test;

/** A run waits at a gate for a person, and goes on, or stops there, by what they answer (ADR 0059). */
class FlowRunnerGatesTest {

    private static final String FLOW = "Product meetings";

    private final FlowRunFakes.Runs runs = new FlowRunFakes.Runs();
    private final FlowRunFakes.Agents agents = new FlowRunFakes.Agents();
    private final FlowRunFakes.Files files = new FlowRunFakes.Files();
    private final FlowRunFakes.Library library = new FlowRunFakes.Library();
    private final FlowRunFakes.Repos repos = new FlowRunFakes.Repos();

    @Test
    void a_run_waits_at_a_gate_with_nothing_running_and_nothing_after_it_done() {
        FlowRunner runner = runner();
        FlowRun run = checked();
        runner.start(run, FLOW);

        assertThat(runs.parked).containsKey(run.id());
        assertThat(runs.status(run)).isNull();
        assertThat(runner.running(run.id())).isFalse();
        assertThat(runs.states(run)).containsEntry("ag", BoxState.DONE).containsEntry("gate", BoxState.ASKING)
                .containsEntry("save", BoxState.WAITING);
        assertThat(files.saved).isEmpty();
        GateCheck gate = runs.gate(run, "gate");
        assertThat(gate.pending()).isTrue();
        assertThat(gate.waitsUntil()).isEqualTo(NOW.plus(Duration.ofHours(48)));
        assertThat(runs.kinds(run)).endsWith(RunEvent.Kind.BOX_DONE, RunEvent.Kind.GATE_ASKED,
                RunEvent.Kind.RUN_WAITING);
        assertThat(runs.event(run, null, RunEvent.Kind.RUN_WAITING).detail().get("gates")).isEqualTo(List.of("gate"));
    }

    @Test
    void approved_the_run_goes_on_with_what_came_in_even_after_a_restart() {
        FlowRun run = checked();
        runner().start(run, FLOW);

        runs.decide(run.id(), "gate", GateCheck.Decision.APPROVED, null, null, NOW);
        // A new runner: this ConXist forgot the run while it waited.
        runner().goOn(run, FLOW);

        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(files.saved).containsExactly("requirements/2026-12-08 Kickoff.md=Answer of " + READER);
        assertThat(runs.states(run)).containsEntry("gate", BoxState.DONE).containsEntry("save", BoxState.DONE);
        assertThat(runs.boxes.get(run.id()).get("gate").answer()).isEqualTo("Answer of " + READER);
        assertThat(runs.event(run, "gate", RunEvent.Kind.GATE_APPROVED).detail()).containsEntry("edited", false);
        assertThat(agents.handed).hasSize(1);
    }

    @Test
    void approved_with_edits_the_boxes_after_it_get_the_edit() {
        FlowRun run = checked();
        runner().start(run, FLOW);

        runs.decide(run.id(), "gate", GateCheck.Decision.APPROVED, "The checked requirements.", null, NOW);
        runner().goOn(run, FLOW);

        assertThat(files.saved).containsExactly("requirements/2026-12-08 Kickoff.md=The checked requirements.");
        assertThat(runs.event(run, "gate", RunEvent.Kind.GATE_APPROVED).detail()).containsEntry("edited", true);
    }

    @Test
    void rejected_nothing_after_the_gate_runs_and_the_run_stops() {
        FlowRun run = checked();
        runner().start(run, FLOW);

        runs.decide(run.id(), "gate", GateCheck.Decision.REJECTED, null, "Wrong meeting", NOW);
        runner().goOn(run, FLOW);

        assertThat(runs.status(run)).isEqualTo(RunStatus.STOPPED);
        assertThat(files.saved).isEmpty();
        assertThat(runs.states(run)).containsEntry("gate", BoxState.NOT_RUN).containsEntry("save", BoxState.NOT_RUN);
        assertThat(runs.kinds(run)).contains(RunEvent.Kind.GATE_REJECTED, RunEvent.Kind.BOX_NOT_RUN);
        assertThat(runs.event(run, "gate", RunEvent.Kind.GATE_REJECTED).detail()).isEmpty();
    }

    @Test
    void no_answer_in_time_never_approves_the_run_stops_there() {
        FlowRun run = checked();
        runner().start(run, FLOW);

        runs.decide(run.id(), "gate", GateCheck.Decision.EXPIRED, null, null, NOW.plus(Duration.ofDays(2)));
        runner().goOn(run, FLOW);

        assertThat(runs.status(run)).isEqualTo(RunStatus.STOPPED);
        assertThat(files.saved).isEmpty();
        assertThat(runs.kinds(run)).contains(RunEvent.Kind.GATE_EXPIRED);
    }

    @Test
    void a_waiting_run_stopped_stops_asking() {
        FlowRun run = checked();
        runner().start(run, FLOW);

        assertThat(runner().stop(run, FLOW)).isTrue();

        assertThat(runs.status(run)).isEqualTo(RunStatus.STOPPED);
        assertThat(runs.states(run)).containsEntry("gate", BoxState.NOT_RUN).containsEntry("save", BoxState.NOT_RUN);
        assertThat(runs.gate(run, "gate").decision()).isEqualTo(GateCheck.Decision.CANCELLED);
        assertThat(runner().stop(run, FLOW)).isFalse();
    }

    @Test
    void other_lines_go_on_while_a_gate_asks() {
        FlowRun run = run(new FlowGraph(List.of(source("src"), agent("a", READER), gate("gate"), agent("b", WRITER),
                        save("save")),
                List.of(new Line("src", "a"), new Line("a", "gate"), new Line("src", "b"), new Line("b", "save"))));
        runner().start(run, FLOW);

        assertThat(runs.parked).containsKey(run.id());
        assertThat(runs.states(run)).containsEntry("gate", BoxState.ASKING).containsEntry("b", BoxState.DONE)
                .containsEntry("save", BoxState.DONE);
        assertThat(files.saved).hasSize(1);
    }

    @Test
    void a_restart_leaves_a_waiting_run_waiting() {
        FlowRun run = checked();
        runner().start(run, FLOW);

        assertThat(runner().markCutShort()).isZero();
        assertThat(runs.parked).containsKey(run.id());
        assertThat(runs.gate(run, "gate").pending()).isTrue();
    }

    @Test
    void a_run_cut_short_while_a_gate_asked_asks_again_when_it_continues() {
        FlowRun run = run(new FlowGraph(List.of(source("src"), agent("a", READER), gate("gate"), agent("b", WRITER)),
                List.of(new Line("src", "a"), new Line("a", "gate"), new Line("a", "b"))));
        runs.addEvent(run.id(), new RunEvent(1, NOW, null, RunEvent.Kind.RUN_STARTED, Map.of("by", "BY_HAND")));
        runs.saveBox(run.id(), new BoxRun("src", BoxState.DONE, NOW, NOW, null, null, null, 0));
        runs.saveBox(run.id(), new BoxRun("a", BoxState.DONE, NOW, NOW, "Answer of " + READER, null, null, 0));
        runs.saveBox(run.id(), new BoxRun("gate", BoxState.ASKING, NOW, null, null, null, null, 0));
        runs.saveBox(run.id(), BoxRun.waiting("b").running(NOW));
        runs.ask(run.id(), WORKSPACE, "gate", NOW, NOW.plus(Duration.ofHours(48)));
        assertThat(runner().markCutShort()).isEqualTo(1);
        assertThat(runs.gate(run, "gate").decision()).isEqualTo(GateCheck.Decision.CANCELLED);

        runs.reopen(WORKSPACE, run.id());
        runner().resume(run.reopened(), FLOW, runs.boxes(run.id()), runs.events(run.id(), 0));

        assertThat(runs.states(run)).containsEntry("gate", BoxState.ASKING).containsEntry("b", BoxState.DONE);
        assertThat(runs.gate(run, "gate").pending()).isTrue();
        assertThat(runs.parked).containsKey(run.id());
    }

    @Test
    void a_gate_answered_while_other_boxes_run_goes_on_without_waiting() {
        FlowRunner runner = runner();
        FlowRun run = run(new FlowGraph(List.of(source("src"), agent("a", READER), gate("gate"), save("save"),
                agent("b", WRITER)),
                List.of(new Line("src", "a"), new Line("a", "gate"), new Line("gate", "save"), new Line("src", "b"))));
        agents.beforeAnswer = agentId -> {
            if (agentId.equals(WRITER)) {
                assertThat(runner.answer(run.id(), () -> runs.decide(run.id(), "gate", GateCheck.Decision.APPROVED,
                        null, null, NOW))).isTrue();
                assertThat(runner.goOn(run, FLOW)).isTrue();
            }
        };
        runner.start(run, FLOW);

        assertThat(runs.parked).doesNotContainKey(run.id());
        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(runs.states(run)).containsEntry("gate", BoxState.DONE).containsEntry("save", BoxState.DONE)
                .containsEntry("b", BoxState.DONE);
        assertThat(files.saved).hasSize(1);
    }

    @Test
    void two_gates_ask_together_and_the_run_waits_until_both_are_answered() {
        FlowRun run = run(new FlowGraph(List.of(source("src"), agent("a", READER), gate("g1"), gate("g2"),
                save("save"), agent("b", WRITER)),
                List.of(new Line("src", "a"), new Line("a", "g1"), new Line("a", "g2"), new Line("g1", "save"),
                        new Line("g2", "b"))));
        runner().start(run, FLOW);
        assertThat(runs.event(run, null, RunEvent.Kind.RUN_WAITING).detail().get("gates"))
                .isEqualTo(List.of("g1", "g2"));

        runs.decide(run.id(), "g1", GateCheck.Decision.APPROVED, null, null, NOW);
        runner().goOn(run, FLOW);

        assertThat(runs.parked).containsKey(run.id());
        assertThat(runs.status(run)).isNull();
        assertThat(runs.states(run)).containsEntry("save", BoxState.DONE).containsEntry("g2", BoxState.ASKING);

        runs.decide(run.id(), "g2", GateCheck.Decision.REJECTED, null, null, NOW);
        runner().goOn(run, FLOW);

        assertThat(runs.status(run)).isEqualTo(RunStatus.STOPPED);
        assertThat(runs.states(run)).containsEntry("b", BoxState.NOT_RUN);
        assertThat(agents.handed).hasSize(1);
    }

    @Test
    void an_approval_a_restart_kept_from_going_on_is_applied_when_the_run_continues() {
        FlowRun run = checked();
        runs.addEvent(run.id(), new RunEvent(1, NOW, null, RunEvent.Kind.RUN_STARTED, Map.of("by", "BY_HAND")));
        runs.saveBox(run.id(), new BoxRun("src", BoxState.DONE, NOW, NOW, null, null, null, 0));
        runs.saveBox(run.id(), new BoxRun("ag", BoxState.DONE, NOW, NOW, "Answer of " + READER, null, null, 0));
        runs.saveBox(run.id(), new BoxRun("gate", BoxState.ASKING, NOW, null, null, null, null, 0));
        runs.ask(run.id(), WORKSPACE, "gate", NOW, NOW.plus(Duration.ofHours(48)));
        runs.decide(run.id(), "gate", GateCheck.Decision.APPROVED, "Checked.", null, NOW);
        assertThat(runner().markCutShort()).isEqualTo(1);
        assertThat(runs.gate(run, "gate").decision()).isEqualTo(GateCheck.Decision.APPROVED);

        runs.reopen(WORKSPACE, run.id());
        runner().resume(run.reopened(), FLOW, runs.boxes(run.id()), runs.events(run.id(), 0));

        assertThat(runs.status(run)).isEqualTo(RunStatus.DONE);
        assertThat(runs.states(run)).containsEntry("gate", BoxState.DONE).containsEntry("save", BoxState.DONE);
        assertThat(files.saved).containsExactly("requirements/2026-12-08 Flow run.md=Checked.");
    }

    @Test
    void an_answer_never_crosses_a_stop() {
        FlowRunner runner = runner();
        FlowRun run = run(new FlowGraph(List.of(source("src"), agent("a", READER), gate("gate"), save("save"),
                agent("b", WRITER)),
                List.of(new Line("src", "a"), new Line("a", "gate"), new Line("gate", "save"), new Line("src", "b"))));
        agents.beforeAnswer = agentId -> {
            if (agentId.equals(WRITER)) {
                assertThat(runner.stop(run, FLOW)).isTrue();
                assertThat(runner.answer(run.id(), () -> runs.decide(run.id(), "gate", GateCheck.Decision.APPROVED,
                        null, null, NOW))).isFalse();
            }
        };
        runner.start(run, FLOW);

        assertThat(runs.status(run)).isEqualTo(RunStatus.STOPPED);
        assertThat(runs.gate(run, "gate").decision()).isEqualTo(GateCheck.Decision.CANCELLED);
        assertThat(files.saved).isEmpty();
    }

    @Test
    void a_box_that_failed_says_more_than_a_gate_rejected() {
        FlowRun run = run(new FlowGraph(List.of(source("src"), agent("a", READER), gate("gate"), save("save"),
                agent("b", WRITER)),
                List.of(new Line("src", "a"), new Line("a", "gate"), new Line("gate", "save"), new Line("src", "b"))));
        agents.failing = WRITER;
        runner().start(run, FLOW);
        assertThat(runs.parked).containsKey(run.id());

        runs.decide(run.id(), "gate", GateCheck.Decision.REJECTED, null, null, NOW);
        runner().goOn(run, FLOW);

        assertThat(runs.status(run)).isEqualTo(RunStatus.FAILED);
    }

    @Test
    void a_gate_out_of_time_takes_no_answer() {
        FlowRun run = checked();
        runner().start(run, FLOW);

        assertThat(runs.decide(run.id(), "gate", GateCheck.Decision.APPROVED, null, null,
                NOW.plus(Duration.ofHours(48)))).isFalse();
        assertThat(runs.gate(run, "gate").pending()).isTrue();
    }

    /** source, agent, gate, save. */
    private FlowRun checked() {
        return run(new FlowGraph(List.of(source("src"), agent("ag", READER), gate("gate"), save("save")),
                List.of(new Line("src", "ag"), new Line("ag", "gate"), new Line("gate", "save"))));
    }

    private FlowRun run(FlowGraph graph) {
        Map<String, String> labels = new LinkedHashMap<>();
        graph.boxes().stream().filter(box -> box.agent() != null).forEach(box -> labels.put(box.id(),
                agents.names.get(box.agent().agentId())));
        FlowRun run = new FlowRun(UUID.randomUUID(), WORKSPACE, UUID.randomUUID(), RunStatus.RUNNING,
                FlowRun.BY_HAND, NOW, null, graph, labels, null);
        runs.insert(run, graph.boxes().stream().map(box -> BoxRun.waiting(box.id())).toList());
        return run;
    }

    private FlowRunner runner() {
        return new FlowRunner(runs, runs, agents, library, new FlowRunFakes.Live(), repos, new FlowRunFakes.NoFolders(), files,
                Runnable::run, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Box source(String id) {
        return Box.source(id, 20, 100, SourceSettings.source(SOURCE));
    }

    private static Box agent(String id, UUID agentId) {
        return Box.agent(id, 260, 100, new AgentStep(agentId));
    }

    private static Box gate(String id) {
        return Box.gate(id, 500, 100, GateSettings.DEFAULT);
    }

    private static Box save(String id) {
        return Box.save(id, 740, 100, new SaveSettings("requirements/", null, null));
    }
}
