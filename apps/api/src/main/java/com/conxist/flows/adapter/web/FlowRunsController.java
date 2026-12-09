package com.conxist.flows.adapter.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.flows.application.RunFlows;
import com.conxist.platform.RuleViolation;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Run now, a flow's runs and one run's live log (ADR 0054). The app follows a run by asking for the log lines after
 * the last one it has.
 */
@RestController
@RequestMapping("/api/flows/{flowId}/runs")
class FlowRunsController {

    private final RunFlows runFlows;

    FlowRunsController(RunFlows runFlows) {
        this.runFlows = runFlows;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    RunFlows.RunView start(@PathVariable UUID flowId, @RequestParam(defaultValue = "false") boolean draft) {
        return runFlows.start(flowId, draft);
    }

    @GetMapping
    List<RunFlows.RunSummary> list(@PathVariable UUID flowId) {
        return runFlows.list(flowId);
    }

    @GetMapping("/{runId}")
    RunFlows.RunView get(@PathVariable UUID flowId, @PathVariable UUID runId,
            @RequestParam(defaultValue = "0") int after) {
        return runFlows.read(flowId, runId, after);
    }

    @PostMapping("/{runId}/stop")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void stop(@PathVariable UUID flowId, @PathVariable UUID runId) {
        runFlows.stop(flowId, runId);
    }

    /** Continues a run that a restart cut short (ADR 0056). */
    @PostMapping("/{runId}/continue")
    RunFlows.RunView carryOn(@PathVariable UUID flowId, @PathVariable UUID runId) {
        return runFlows.carryOn(flowId, runId);
    }

    /** A gate of the run, with what came into it, for the person who checks it (ADR 0059). */
    @GetMapping("/{runId}/gates/{boxId}")
    RunFlows.GateView gate(@PathVariable UUID flowId, @PathVariable UUID runId, @PathVariable String boxId) {
        return runFlows.gate(flowId, runId, boxId);
    }

    /** A person approves, edits then approves, or rejects what came into a gate; the run goes on from it. */
    @PostMapping("/{runId}/gates/{boxId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decide(@PathVariable UUID flowId, @PathVariable UUID runId, @PathVariable String boxId,
            @RequestBody GateRequest request) {
        if (!"APPROVE".equals(request.decision()) && !"REJECT".equals(request.decision())) {
            throw new RuleViolation("flow-gate.decision-invalid", "Approve or reject the answer.");
        }
        runFlows.decide(flowId, runId, boxId, new RunFlows.GateAnswer(
                "APPROVE".equals(request.decision()), request.text(), request.reason()));
    }

    /** {@code decision} is APPROVE or REJECT; {@code text} an edit to approve; {@code reason} why it was rejected. */
    record GateRequest(String decision, String text, String reason) {
    }

    /** What one box gave the next: customer data, for the person only. */
    @GetMapping("/{runId}/boxes/{boxId}/answer")
    Map<String, String> answer(@PathVariable UUID flowId, @PathVariable UUID runId, @PathVariable String boxId) {
        return Map.of("text", runFlows.answer(flowId, runId, boxId));
    }
}
