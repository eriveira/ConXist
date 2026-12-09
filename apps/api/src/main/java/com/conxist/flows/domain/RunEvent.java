package com.conxist.flows.domain;

import java.time.Instant;
import java.util.Map;

/**
 * One line of a run's log (ADR 0054): what ConXist did, never what a model said. The app words it from its kind.
 *
 * @param boxId  the box it is about, or null for the run as a whole
 * @param detail small facts for the wording, such as a tool's name or a count; can name files, so it is kept sealed
 */
public record RunEvent(int seq, Instant at, String boxId, Kind kind, Map<String, Object> detail) {

    public enum Kind {
        RUN_STARTED,
        /** ConXist restarted under the run ({@code running}: the boxes that were running); the run is STOPPED. */
        RUN_CUT_SHORT,
        /** A person continued a run cut short ({@code by}, {@code from}: the boxes that start again). */
        RUN_CONTINUED,
        /**
         * A source box read its newest item ({@code characters}; {@code item}, and {@code sourceId} for a kept source,
         * say which, so a run that continues reads the same one).
         */
        SOURCE_READ,
        /** A box started; {@code alongside} names the boxes that run at the same time. */
        BOX_STARTED,
        /** Part of what a box needs arrived; {@code for} names the boxes it still waits for. */
        BOX_WAITING,
        /** An agent has tools that change things, which a flow does not offer ({@code tools}). */
        TOOLS_LEFT_OUT,
        /** An agent called a tool ({@code name}, {@code ok}, {@code refused}). */
        TOOL_CALLED,
        /** The data asked for things the agent did not do ({@code count}). */
        REQUESTS_FOUND,
        /** A Save box wrote its file ({@code path}). */
        FILE_SAVED,
        BOX_DONE,
        /** {@code code} and {@code message}. */
        BOX_FAILED,
        /** {@code after}: the box whose failure, or the stop, kept it from running. */
        BOX_NOT_RUN,
        STOP_ASKED,
        /** A gate asks a person ({@code until}: when it stops waiting). */
        GATE_ASKED,
        /** Nothing runs until a person answers the gates asking ({@code gates}). */
        RUN_WAITING,
        /** A person approved what came into a gate ({@code edited}: whether they changed it first). */
        GATE_APPROVED,
        /** A person rejected it: nothing after the gate runs. The reason is kept with the gate, not here. */
        GATE_REJECTED,
        /** No one answered in time: nothing after the gate runs, and it never goes on by itself. */
        GATE_EXPIRED,
        /** {@code status}. */
        RUN_ENDED
    }

    public RunEvent {
        detail = detail == null ? Map.of() : Map.copyOf(detail);
    }
}
