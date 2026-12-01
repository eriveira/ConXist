package com.conxist.flows.adapter.persistence;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import com.conxist.flows.domain.AgentStep;
import com.conxist.flows.domain.Box;
import com.conxist.flows.domain.BoxKind;
import com.conxist.flows.domain.FlowGraph;
import com.conxist.flows.domain.Line;
import com.conxist.flows.domain.SaveSettings;
import com.conxist.flows.domain.Schedule;
import com.conxist.flows.domain.StartOn;
import com.conxist.flows.domain.StartSettings;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores a flow's drawing as JSON. The stored shape is its own record, versioned by {@code v}, so the domain can
 * change without breaking drawings already saved.
 */
final class JsonFlowGraphs {

    private static final int SHAPE = 1;

    private final JsonMapper json = JsonMapper.builder().build();

    String write(FlowGraph graph) {
        return json.writeValueAsString(new Stored(SHAPE, graph.boxes().stream().map(JsonFlowGraphs::stored).toList(),
                graph.lines().stream().map(line -> new StoredLine(line.from(), line.to())).toList()));
    }

    FlowGraph read(String text) {
        JsonNode tree = json.readTree(text);
        int shape = tree.path("v").asInt();
        if (shape != SHAPE) {
            throw new IllegalStateException("Unknown flow drawing shape " + shape);
        }
        Stored stored = json.treeToValue(tree, Stored.class);
        return new FlowGraph(stored.boxes().stream().map(JsonFlowGraphs::box).toList(),
                stored.lines().stream().map(line -> new Line(line.from(), line.to())).toList());
    }

    private static StoredBox stored(Box box) {
        StartSettings start = box.start();
        Schedule schedule = start == null ? null : start.schedule();
        return new StoredBox(box.id(), box.kind().name(), box.x(), box.y(),
                start == null ? null : new StoredStart(start.on().name(), start.sourceId(), start.folder(),
                        schedule == null ? null : schedule.repeats().name(),
                        schedule == null ? null : schedule.at().toString(),
                        start.until() == null ? null : start.until().toString()),
                box.agent() == null ? null : new StoredAgent(box.agent().agentId(), box.agent().version()),
                box.save() == null ? null
                        : new StoredSave(box.save().folder(), box.save().fileName(), box.save().ifTaken().name()));
    }

    private static Box box(StoredBox stored) {
        StoredStart start = stored.start();
        return new Box(stored.id(), BoxKind.valueOf(stored.kind()), stored.x(), stored.y(),
                start == null ? null : new StartSettings(StartOn.valueOf(start.on()), start.sourceId(), start.folder(),
                        start.repeats() == null ? null
                                : new Schedule(Schedule.Repeats.valueOf(start.repeats()), LocalTime.parse(start.at())),
                        start.until() == null ? null : LocalDate.parse(start.until())),
                stored.agent() == null ? null : new AgentStep(stored.agent().agentId(), stored.agent().version()),
                stored.save() == null ? null : new SaveSettings(stored.save().folder(), stored.save().fileName(),
                        SaveSettings.IfTaken.valueOf(stored.save().ifTaken())));
    }

    record Stored(int v, List<StoredBox> boxes, List<StoredLine> lines) {
    }

    record StoredBox(String id, String kind, int x, int y, StoredStart start, StoredAgent agent, StoredSave save) {
    }

    record StoredStart(String on, UUID sourceId, String folder, String repeats, String at, String until) {
    }

    record StoredAgent(UUID agentId, int version) {
    }

    record StoredSave(String folder, String fileName, String ifTaken) {
    }

    record StoredLine(String from, String to) {
    }
}
