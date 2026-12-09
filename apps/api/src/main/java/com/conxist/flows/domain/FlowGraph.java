package com.conxist.flows.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A flow as drawn: its boxes and the lines between them. Every line must be one that can work (see
 * {@link #refusal(Box, Box)}); a drawing that is not finished yet is fine, and {@link #problems()} says what is missing.
 * Agents give back plain text (ADR 0023), so a line always carries text and only its two ends are checked. When the
 * flow runs is set once for the whole flow ({@link FlowRuns}).
 */
public record FlowGraph(FlowRuns runs, List<Box> boxes, List<Line> lines) {

    public static final int MAX_BOXES = 60;
    public static final int MAX_LINES = 120;
    public static final FlowGraph EMPTY = new FlowGraph(FlowRuns.NEW_ITEMS, List.of(), List.of());

    public FlowGraph {
        runs = runs == null ? FlowRuns.NEW_ITEMS : runs;
        boxes = List.copyOf(boxes == null ? List.of() : boxes);
        lines = List.copyOf(lines == null ? List.of() : lines);
        if (boxes.size() > MAX_BOXES) {
            throw new InvalidFlow("too-many-boxes", "A flow can have up to " + MAX_BOXES + " boxes.");
        }
        if (lines.size() > MAX_LINES) {
            throw new InvalidFlow("too-many-lines", "A flow can have up to " + MAX_LINES + " lines.");
        }
        Map<String, Box> byId = new HashMap<>();
        Set<SourceSettings> read = new HashSet<>();
        for (Box box : boxes) {
            if (byId.putIfAbsent(box.id(), box) != null) {
                throw new InvalidFlow("box-twice", "Two boxes on the canvas have the same id.");
            }
            if (box.kind() == BoxKind.SOURCE && !read.add(box.source())) {
                throw new InvalidFlow("source-twice", "This source is on the canvas already.");
            }
        }
        // Each line is checked against the lines before it, as if the person drew them in this order.
        List<Line> drawn = new ArrayList<>();
        for (Line line : lines) {
            Box from = line == null ? null : byId.get(line.from());
            Box to = line == null ? null : byId.get(line.to());
            if (from == null || to == null) {
                throw new InvalidFlow("line-unknown-box", "A line ends at a box that is not on the canvas.");
            }
            Optional<String> refusal = refusal(drawn, from, to);
            if (refusal.isPresent()) {
                throw new InvalidFlow("line." + refusal.get(), message(refusal.get()));
            }
            drawn.add(line);
        }
    }

    /** A drawing that runs on each new meeting or file, the default. */
    public FlowGraph(List<Box> boxes, List<Line> lines) {
        this(FlowRuns.NEW_ITEMS, boxes, lines);
    }

    /**
     * Whether the two drawings do the same work (ADR 0057): when the flow runs, the same boxes with the same settings
     * and the same lines. Where a box sits on the canvas is not work, so moving one is not a change to publish.
     */
    public boolean sameWork(FlowGraph other) {
        if (other == null || !Objects.equals(runs, other.runs())) {
            return false;
        }
        return Set.copyOf(lines).equals(Set.copyOf(other.lines()))
                && placeless(boxes).equals(placeless(other.boxes()));
    }

    private static Set<Box> placeless(List<Box> boxes) {
        return boxes.stream().map(box -> new Box(box.id(), box.kind(), 0, 0, box.source(), box.agent(), box.save(),
                box.gate())).collect(Collectors.toUnmodifiableSet());
    }

    /** Why a line from {@code from} to {@code to} can't be drawn on this canvas, or empty when it can. */
    public Optional<String> refusal(Box from, Box to) {
        return refusal(lines, from, to);
    }

    private static Optional<String> refusal(List<Line> lines, Box from, Box to) {
        if (from.id().equals(to.id())) {
            return Optional.of("self");
        }
        if (to.kind() == BoxKind.SOURCE) {
            return Optional.of("into-source");
        }
        if (from.kind() == BoxKind.SAVE) {
            return Optional.of("out-of-save");
        }
        if (from.kind() == BoxKind.SOURCE && to.kind() == BoxKind.SAVE) {
            return Optional.of("source-to-save");
        }
        if (from.kind() == BoxKind.SOURCE && to.kind() == BoxKind.GATE) {
            return Optional.of("source-to-gate");
        }
        if (lines.contains(new Line(from.id(), to.id()))) {
            return Optional.of("twice");
        }
        if (to.kind() == BoxKind.SAVE && lines.stream().anyMatch(line -> line.to().equals(to.id()))) {
            return Optional.of("save-takes-one");
        }
        if (to.kind() == BoxKind.GATE && lines.stream().anyMatch(line -> line.to().equals(to.id()))) {
            return Optional.of("gate-takes-one");
        }
        if (reaches(lines, to.id(), from.id())) {
            return Optional.of("loop");
        }
        return Optional.empty();
    }

    private static boolean reaches(List<Line> lines, String from, String to) {
        Set<String> seen = new HashSet<>();
        List<String> next = new ArrayList<>(List.of(from));
        while (!next.isEmpty()) {
            String id = next.removeLast();
            if (id.equals(to)) {
                return true;
            }
            if (seen.add(id)) {
                lines.stream().filter(line -> line.from().equals(id)).map(Line::to).forEach(next::add);
            }
        }
        return false;
    }

    static String message(String refusal) {
        return switch (refusal) {
            case "self" -> "A box can't connect to itself.";
            case "into-source" -> "A source is where the flow reads from, so nothing connects into it.";
            case "out-of-save" -> "Save to a folder ends the flow. Nothing goes out of it.";
            case "source-to-save" -> "Save to a folder saves what an agent gave back. Put an agent between them.";
            case "twice" -> "These boxes are already connected.";
            case "save-takes-one" -> "Save to a folder takes one agent's answer. Add another Save to a folder.";
            case "source-to-gate" -> "A gate checks what an agent gave back. Put an agent between them.";
            case "gate-takes-one" -> "A gate checks one answer. Add another gate.";
            case "loop" -> "That would loop back. A flow only goes forward.";
            default -> "This line can't be drawn.";
        };
    }

    /** What to fix before the flow can run, in the order of the boxes. Agents are checked by the caller. */
    public List<FlowProblem> problems() {
        List<FlowProblem> problems = new ArrayList<>();
        if (boxes.stream().noneMatch(box -> box.kind() == BoxKind.SOURCE)) {
            problems.add(new FlowProblem(FlowProblem.SOURCE_MISSING, null));
        }
        for (Box box : boxes) {
            if (box.kind() != BoxKind.SOURCE && lines.stream().noneMatch(line -> line.to().equals(box.id()))) {
                problems.add(new FlowProblem(FlowProblem.NOTHING_IN, box.id()));
            }
            if (box.kind() == BoxKind.AGENT && box.agent().agentId() == null) {
                problems.add(new FlowProblem(FlowProblem.AGENT_NOT_PICKED, box.id()));
            }
            if (box.kind() == BoxKind.SAVE && box.save().folder() == null) {
                problems.add(new FlowProblem(FlowProblem.FOLDER_NOT_PICKED, box.id()));
            }
            if (box.kind() == BoxKind.GATE && lines.stream().noneMatch(line -> line.from().equals(box.id()))) {
                problems.add(new FlowProblem(FlowProblem.NOTHING_AFTER, box.id()));
            }
        }
        return List.copyOf(problems);
    }

    public Optional<Box> box(String id) {
        return boxes.stream().filter(box -> box.id().equals(id)).findFirst();
    }
}
