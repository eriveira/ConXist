package com.conxist.flows.adapter.web;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import com.conxist.flows.application.CreateFlow;
import com.conxist.flows.application.DeleteFlow;
import com.conxist.flows.application.FlowSummary;
import com.conxist.flows.application.FlowVersions;
import com.conxist.flows.application.FlowView;
import com.conxist.flows.application.ListFlows;
import com.conxist.flows.application.ReadFlow;
import com.conxist.flows.application.SaveFlow;
import com.conxist.flows.domain.AgentStep;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowRuns;
import com.conxist.flows.domain.Line;
import com.conxist.flows.domain.GateSettings;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.Schedule;
import com.conxist.flows.domain.SourceSettings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Flows of the workspace the request names: list, create, save the drawing, delete (ADR 0043). */
@RestController
@RequestMapping("/api/flows")
class FlowsController {

    /** Bounds what is read before the rules in the domain apply. */
    private static final int MAX_LINE_INPUT = 1_000;
    private static final int MAX_TEXT_INPUT = 2_000;
    private static final int MAX_ID_INPUT = 64;

    private final CreateFlow createFlow;
    private final ListFlows listFlows;
    private final ReadFlow readFlow;
    private final SaveFlow saveFlow;
    private final DeleteFlow deleteFlow;
    private final FlowVersions versions;

    FlowsController(CreateFlow createFlow, ListFlows listFlows, ReadFlow readFlow, SaveFlow saveFlow,
            DeleteFlow deleteFlow, FlowVersions versions) {
        this.createFlow = createFlow;
        this.listFlows = listFlows;
        this.readFlow = readFlow;
        this.saveFlow = saveFlow;
        this.deleteFlow = deleteFlow;
        this.versions = versions;
    }

    @GetMapping
    List<FlowSummary> list() {
        return listFlows.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    FlowView create(@Valid @RequestBody CreateRequest request) {
        return createFlow.create(request.name(), request.description());
    }

    @GetMapping("/{flowId}")
    FlowView get(@PathVariable UUID flowId) {
        return readFlow.get(flowId);
    }

    /** Saves the name, what it does and the drawing, if the flow is still at {@code revision} (409 flow.changed). */
    @PutMapping("/{flowId}")
    FlowView save(@PathVariable UUID flowId, @Valid @RequestBody SaveRequest request) {
        return saveFlow.save(flowId, request.revision(), request.name(), request.description(),
                request.draft().toGraph());
    }

    @DeleteMapping("/{flowId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID flowId, @RequestParam long revision) {
        deleteFlow.delete(flowId, revision);
    }

    /** Keeps the draft as the next version, if the flow is still at {@code revision} (ADR 0057). */
    @PostMapping("/{flowId}/publish")
    FlowView publish(@PathVariable UUID flowId, @Valid @RequestBody PublishRequest request) {
        return versions.publish(flowId, request.revision(), request.note());
    }

    @GetMapping("/{flowId}/versions")
    List<FlowVersions.VersionSummary> versions(@PathVariable UUID flowId) {
        return versions.list(flowId);
    }

    @GetMapping("/{flowId}/versions/{number}")
    FlowVersions.VersionView version(@PathVariable UUID flowId, @PathVariable int number) {
        return versions.read(flowId, number);
    }

    /** Puts a version into the draft; the live one throws the draft's changes away. */
    @PostMapping("/{flowId}/versions/{number}/restore")
    FlowView restore(@PathVariable UUID flowId, @PathVariable int number, @Valid @RequestBody RestoreRequest request) {
        return versions.restore(flowId, number, request.revision());
    }

    record PublishRequest(@NotNull Long revision, @Size(max = MAX_LINE_INPUT) String note) {
    }

    record RestoreRequest(@NotNull Long revision) {
    }

    record CreateRequest(@Size(max = MAX_LINE_INPUT) String name, @Size(max = MAX_TEXT_INPUT) String description) {
    }

    record SaveRequest(@NotNull Long revision, @Size(max = MAX_LINE_INPUT) String name,
            @Size(max = MAX_TEXT_INPUT) String description, @NotNull @Valid DraftBody draft) {
    }

    record DraftBody(@Valid RunsBody runs, @Size(max = FlowGraph.MAX_BOXES) List<@NotNull @Valid BoxBody> boxes,
            @Size(max = FlowGraph.MAX_LINES) List<@NotNull @Valid LineBody> lines) {

        FlowGraph toGraph() {
            return new FlowGraph(runs == null ? null : runs.toRuns(), boxes == null ? List.of() : boxes.stream().map(BoxBody::toBox).toList(),
                    lines == null ? List.of() : lines.stream().map(line -> new Line(line.from(), line.to())).toList());
        }
    }

    record RunsBody(FlowRuns.On on, @Valid ScheduleBody schedule, LocalDate until) {

        FlowRuns toRuns() {
            return new FlowRuns(on, schedule == null || schedule.repeats() == null ? null
                    : new Schedule(schedule.repeats(), schedule.at()), until);
        }
    }

    record BoxBody(@Size(max = MAX_ID_INPUT) String id, @NotNull BoxKind kind, int x, int y, @Valid SourceBody source,
            @Valid AgentBody agent, @Valid SaveBody save, @Valid GateBody gate) {

        Box toBox() {
            return new Box(id, kind, x, y, source == null ? null : new SourceSettings(source.sourceId(),
                    source.folder(), source.connectionId()),
                    agent == null ? null : new AgentStep(agent.agentId(), agent.version()),
                    save == null ? null : new SaveSettings(save.folder(), save.fileName(), save.ifTaken()),
                    gate == null ? null : new GateSettings(gate.name(), gate.lookFor(), gate.waitHours()));
        }
    }

    record SourceBody(UUID sourceId, @Size(max = MAX_LINE_INPUT) String folder, UUID connectionId) {
    }

    record ScheduleBody(Schedule.Repeats repeats, LocalTime at) {
    }

    record AgentBody(UUID agentId, int version) {
    }

    record SaveBody(@Size(max = MAX_LINE_INPUT) String folder, @Size(max = MAX_LINE_INPUT) String fileName,
            SaveSettings.IfTaken ifTaken) {
    }

    record GateBody(@Size(max = MAX_LINE_INPUT) String name, @Size(max = MAX_TEXT_INPUT) String lookFor, int waitHours) {
    }

    record LineBody(@Size(max = MAX_ID_INPUT) String from, @Size(max = MAX_ID_INPUT) String to) {
    }
}
