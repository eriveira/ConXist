package com.conxist.flows.adapter.persistence;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.conxist.flows.domain.AgentStep;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.FlowRuns;
import com.conxist.flows.domain.Line;
import com.conxist.flows.domain.GateSettings;
import com.conxist.flows.domain.RepositoryRead;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.Schedule;
import com.conxist.flows.domain.SourceSettings;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores a flow's drawing as JSON. The stored shape is its own record, versioned by {@code v}, so the domain can
 * change without breaking drawings already saved. Shape 1 (ADR 0043) had start boxes; it reads as shape 2 (ADR 0044):
 * a start that read a source or a folder becomes a source box and gives the flow when it runs, and a start on a
 * schedule or by hand gives only when it runs.
 */
final class JsonFlowGraphs {

    private static final int SHAPE = 2;
    private static final int STARTS = 1;

    private final JsonMapper json = JsonMapper.builder().build();

    String write(FlowGraph graph) {
        FlowRuns runs = graph.runs();
        Schedule schedule = runs.schedule();
        return json.writeValueAsString(new Stored(SHAPE,
                new StoredRuns(runs.on().name(), schedule == null ? null : schedule.repeats().name(),
                        schedule == null ? null : schedule.at().toString(),
                        runs.until() == null ? null : runs.until().toString()),
                graph.boxes().stream().map(JsonFlowGraphs::stored).toList(),
                graph.lines().stream().map(line -> new StoredLine(line.from(), line.to())).toList()));
    }

    FlowGraph read(String text) {
        JsonNode tree = json.readTree(text);
        int shape = tree.path("v").asInt();
        if (shape == STARTS) {
            return fromStarts(json.treeToValue(tree, StoredWithStarts.class));
        }
        if (shape != SHAPE) {
            throw new IllegalStateException("Unknown flow drawing shape " + shape);
        }
        Stored stored = json.treeToValue(tree, Stored.class);
        StoredRuns runs = stored.runs();
        return new FlowGraph(runs == null ? null : runs(runs.on(), runs.repeats(), runs.at(), runs.until()),
                stored.boxes().stream().map(JsonFlowGraphs::box).toList(), lines(stored.lines()));
    }

    private static FlowRuns runs(String on, String repeats, String at, String until) {
        return new FlowRuns(FlowRuns.On.valueOf(on),
                repeats == null ? null : new Schedule(Schedule.Repeats.valueOf(repeats), LocalTime.parse(at)),
                until == null ? null : LocalDate.parse(until));
    }

    private static List<Line> lines(List<StoredLine> stored) {
        return stored.stream().map(line -> new Line(line.from(), line.to())).toList();
    }

    private static StoredBox stored(Box box) {
        return new StoredBox(box.id(), box.kind().name(), box.x(), box.y(),
                box.source() == null ? null : new StoredSource(box.source().sourceId(), box.source().folder(),
                        box.source().connectionId(), stored(box.source().repository())),
                box.agent() == null ? null : new StoredAgent(box.agent().agentId()),
                box.save() == null ? null
                        : new StoredSave(box.save().folder(), box.save().fileName(), box.save().ifTaken().name(),
                                box.save().place() == SaveSettings.Place.COMPUTER ? box.save().place().name() : null),
                box.gate() == null ? null
                        : new StoredGate(box.gate().name(), box.gate().lookFor(), box.gate().waitHours()));
    }

    private static Box box(StoredBox stored) {
        return new Box(stored.id(), BoxKind.valueOf(stored.kind()), stored.x(), stored.y(),
                stored.source() == null ? null : new SourceSettings(stored.source().sourceId(),
                        stored.source().folder(), stored.source().connectionId(), repository(stored.source().repository())),
                agent(stored.agent()), save(stored.save()), stored.gate() == null ? null
                        : new GateSettings(stored.gate().name(), stored.gate().lookFor(), stored.gate().waitHours()));
    }

    private static StoredRepository stored(RepositoryRead repository) {
        return repository == null ? null
                : new StoredRepository(repository.name(), repository.reads().name(), repository.branch());
    }

    private static RepositoryRead repository(StoredRepository stored) {
        return stored == null ? null
                : new RepositoryRead(stored.name(), RepositoryRead.Reads.valueOf(stored.reads()), stored.branch());
    }

    private static AgentStep agent(StoredAgent agent) {
        return agent == null ? null : new AgentStep(agent.agentId());
    }

    private static SaveSettings save(StoredSave save) {
        return save == null ? null
                : new SaveSettings(save.folder(), save.fileName(), SaveSettings.IfTaken.valueOf(save.ifTaken()),
                        save.place() == null ? SaveSettings.Place.STORAGE : SaveSettings.Place.valueOf(save.place()));
    }

    /**
     * A shape 1 drawing: its starts give when the flow runs, and starts with nothing to read go with their lines. When
     * the starts don't agree, or one waited for "any source" or no folder, the flow runs only by hand (the safest
     * reading), until the earliest end date any start had.
     */
    private static FlowGraph fromStarts(StoredWithStarts stored) {
        List<FlowRuns> said = new ArrayList<>();
        boolean unclear = false;
        List<Box> boxes = new ArrayList<>();
        Set<String> gone = new HashSet<>();
        Set<SourceSettings> read = new HashSet<>();
        for (StoredOldBox old : stored.boxes()) {
            if (!"START".equals(old.kind())) {
                boxes.add(new Box(old.id(), BoxKind.valueOf(old.kind()), old.x(), old.y(), null, agent(old.agent()),
                        save(old.save())));
                continue;
            }
            StoredStart start = old.start();
            String on = start == null ? "BY_HAND" : start.on();
            said.add(switch (on) {
                case "SCHEDULE" -> runs("SCHEDULE", start.repeats(), start.at(), start.until());
                case "BY_HAND" -> runs("BY_HAND", null, null, start == null ? null : start.until());
                default -> runs("NEW_ITEMS", null, null, start.until());
            });
            SourceSettings source = "MEETING_KEPT".equals(on) && start.sourceId() != null
                    ? SourceSettings.source(start.sourceId())
                    : "FILE_LANDS".equals(on) && start.folder() != null ? SourceSettings.folder(start.folder()) : null;
            // A start with nothing to read, or reading what another start already reads, goes with its lines.
            unclear |= source == null && !"SCHEDULE".equals(on) && !"BY_HAND".equals(on);
            if (source != null && read.add(source)) {
                boxes.add(Box.source(old.id(), old.x(), old.y(), source));
            } else {
                gone.add(old.id());
            }
        }
        FlowRuns runs = said.isEmpty() ? null : said.getFirst();
        if (unclear || said.stream().distinct().count() > 1) {
            runs = new FlowRuns(FlowRuns.On.BY_HAND, null, said.stream().map(FlowRuns::until)
                    .filter(java.util.Objects::nonNull).min(LocalDate::compareTo).orElse(null));
        }
        return new FlowGraph(runs, boxes, lines(stored.lines().stream()
                .filter(line -> !gone.contains(line.from()) && !gone.contains(line.to())).toList()));
    }

    record Stored(int v, StoredRuns runs, List<StoredBox> boxes, List<StoredLine> lines) {
    }

    record StoredRuns(String on, String repeats, String at, String until) {
    }

    /** {@code gate} is new with gates (2026-12-07); drawings saved before have none. */
    record StoredBox(String id, String kind, int x, int y, StoredSource source, StoredAgent agent, StoredSave save,
            StoredGate gate) {
    }

    record StoredGate(String name, String lookFor, int waitHours) {
    }

    /** {@code connectionId} is new in ADR 0045 and {@code repository} in ADR 0068; drawings saved before have none. */
    record StoredSource(UUID sourceId, String folder, UUID connectionId, StoredRepository repository) {
    }

    record StoredRepository(String name, String reads, String branch) {
    }

    /** An agent box stayed on an agent version before ADR 0066; that number is ignored when read. */
    @JsonIgnoreProperties({"version"})
    record StoredAgent(UUID agentId) {
    }

    /** {@code place} is new in ADR 0067; drawings saved before have none, which is the workspace's storage. */
    record StoredSave(String folder, String fileName, String ifTaken, String place) {
    }

    record StoredLine(String from, String to) {
    }

    record StoredWithStarts(int v, List<StoredOldBox> boxes, List<StoredLine> lines) {
    }

    record StoredOldBox(String id, String kind, int x, int y, StoredStart start, StoredAgent agent, StoredSave save) {
    }

    record StoredStart(String on, UUID sourceId, String folder, String repeats, String at, String until) {
    }
}
