package com.conxist.flows.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Works out from the lines what a run does next (ADR 0053, ADR 0054): a source starts, a box starts once every box
 * into it is done, and a box after one that failed or did not run does not run either. Boxes ready together run at the
 * same time.
 */
public final class RunPlan {

    private final FlowGraph graph;
    private final Map<String, List<String>> inputs = new LinkedHashMap<>();
    private final Map<String, List<String>> outputs = new LinkedHashMap<>();

    public RunPlan(FlowGraph graph) {
        this.graph = graph;
        graph.boxes().forEach(box -> {
            inputs.put(box.id(), new ArrayList<>());
            outputs.put(box.id(), new ArrayList<>());
        });
        graph.lines().forEach(line -> {
            inputs.get(line.to()).add(line.from());
            outputs.get(line.from()).add(line.to());
        });
    }

    public List<String> inputs(String boxId) {
        return List.copyOf(inputs.getOrDefault(boxId, List.of()));
    }

    public List<String> outputs(String boxId) {
        return List.copyOf(outputs.getOrDefault(boxId, List.of()));
    }

    /** The waiting boxes whose inputs are all done: sources at the start, in drawing order. */
    public List<String> ready(Map<String, BoxState> states) {
        return graph.boxes().stream().map(Box::id)
                .filter(id -> states.get(id) == BoxState.WAITING)
                .filter(id -> inputs.get(id).stream().allMatch(in -> states.get(in) == BoxState.DONE))
                .toList();
    }

    /**
     * A waiting box that can no longer run, and the box before it that kept it from running: one that failed or did
     * not run.
     */
    public Optional<Blocked> blocked(Map<String, BoxState> states) {
        for (Box box : graph.boxes()) {
            if (states.get(box.id()) != BoxState.WAITING) {
                continue;
            }
            Optional<String> after = inputs.get(box.id()).stream()
                    .filter(in -> states.get(in) == BoxState.FAILED || states.get(in) == BoxState.NOT_RUN).findFirst();
            if (after.isPresent()) {
                return Optional.of(new Blocked(box.id(), after.get()));
            }
        }
        return Optional.empty();
    }

    /** The inputs of a box not done yet. */
    public List<String> waitingFor(String boxId, Map<String, BoxState> states) {
        return inputs.get(boxId).stream().filter(in -> states.get(in) != BoxState.DONE).toList();
    }

    public record Blocked(String boxId, String after) {
    }
}
