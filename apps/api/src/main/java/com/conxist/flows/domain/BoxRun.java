package com.conxist.flows.domain;

import java.time.Instant;

/**
 * What one box did in a run (ADR 0054).
 *
 * @param answer  what it gave the boxes after it: a source's text or an agent's answer (customer data); null until done
 * @param failure why it failed, as a stable code; null unless FAILED
 * @param message ConXist's own words for the failure, never customer data
 */
public record BoxRun(String boxId, BoxState state, Instant startedAt, Instant endedAt, String answer, String failure,
        String message, int toolCalls) {

    public static BoxRun waiting(String boxId) {
        return new BoxRun(boxId, BoxState.WAITING, null, null, null, null, null, 0);
    }

    public BoxRun running(Instant now) {
        return new BoxRun(boxId, BoxState.RUNNING, now, null, null, null, null, 0);
    }

    public BoxRun done(Instant now, String given, int calls) {
        return new BoxRun(boxId, BoxState.DONE, startedAt, now, given, null, null, calls);
    }

    public BoxRun failed(Instant now, String code, String why, int calls) {
        return new BoxRun(boxId, BoxState.FAILED, startedAt, now, null, code, why, calls);
    }

    public BoxRun notRun() {
        return new BoxRun(boxId, BoxState.NOT_RUN, null, null, null, null, null, 0);
    }
}
