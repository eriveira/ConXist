package com.conxist.flows.domain;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One box on a flow's canvas, where the person put it, and its settings. Only the settings of its own kind are kept.
 *
 * @param id unique in the flow, chosen by the app (letters, digits and dashes, up to 40)
 * @param x  from the canvas's left edge, in canvas units
 * @param y  from the canvas's top edge
 */
public record Box(String id, BoxKind kind, int x, int y, SourceSettings source, AgentStep agent, SaveSettings save,
        GateSettings gate) {

    public static final int MAX_POSITION = 4_000;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9-]{1,40}");

    public Box {
        if (id == null || !ID.matcher(id).matches()) {
            throw new InvalidFlow("box-id-invalid", "A box on the canvas has no valid id.");
        }
        Objects.requireNonNull(kind, "kind");
        x = Math.clamp(x, 0, MAX_POSITION);
        y = Math.clamp(y, 0, MAX_POSITION);
        if (kind == BoxKind.SOURCE && source == null) {
            throw new InvalidFlow("source-invalid", "A source box reads one source or one folder.");
        }
        source = kind == BoxKind.SOURCE ? source : null;
        agent = kind == BoxKind.AGENT ? (agent == null ? AgentStep.NONE : agent) : null;
        save = kind == BoxKind.SAVE ? (save == null ? SaveSettings.EMPTY : save) : null;
        gate = kind == BoxKind.GATE ? (gate == null ? GateSettings.DEFAULT : gate) : null;
    }

    /** A box of any kind but a gate. */
    public Box(String id, BoxKind kind, int x, int y, SourceSettings source, AgentStep agent, SaveSettings save) {
        this(id, kind, x, y, source, agent, save, null);
    }

    public static Box source(String id, int x, int y, SourceSettings source) {
        return new Box(id, BoxKind.SOURCE, x, y, source, null, null);
    }

    public static Box agent(String id, int x, int y, AgentStep agent) {
        return new Box(id, BoxKind.AGENT, x, y, null, agent, null);
    }

    public static Box save(String id, int x, int y, SaveSettings save) {
        return new Box(id, BoxKind.SAVE, x, y, null, null, save);
    }

    public static Box gate(String id, int x, int y, GateSettings gate) {
        return new Box(id, BoxKind.GATE, x, y, null, null, null, gate);
    }
}
