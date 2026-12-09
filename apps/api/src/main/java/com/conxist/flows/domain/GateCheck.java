package com.conxist.flows.domain;

import java.time.Instant;

/**
 * A gate of a run asking a person (ADR 0059): when it asked, until when it waits, and how it was answered.
 *
 * @param decision null while it waits
 * @param answer   the text a person edited before approving (customer data, sealed); null otherwise
 * @param reason   why a person rejected it, if they said; kept with the run and never sent to a model (sealed)
 */
public record GateCheck(String boxId, Instant askedAt, Instant waitsUntil, Decision decision, String answer,
        String reason, Instant decidedAt) {

    /** The most characters an edited answer may have: as much as a test run takes in (ADR 0012). */
    public static final int MAX_ANSWER_LENGTH = 150_000;
    public static final int MAX_REASON_LENGTH = 500;

    public enum Decision {
        APPROVED,
        REJECTED,
        /** No one answered in time. A gate never approves by itself. */
        EXPIRED,
        /** The run stopped, or a restart cut it short, while the gate waited. */
        CANCELLED;

        /** Whether the boxes after the gate run. */
        public boolean goesOn() {
            return this == APPROVED;
        }
    }

    public boolean pending() {
        return decision == null;
    }

    public boolean edited() {
        return answer != null;
    }
}
