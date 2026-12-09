package com.conxist.flows.domain;

/** Where one box of a flow run is (ADR 0054). */
public enum BoxState {
    /** Not started: what comes into it has not all arrived. */
    WAITING,
    RUNNING,
    /** A gate waiting for a person to approve, edit then approve, or reject what came in (ADR 0059). */
    ASKING,
    DONE,
    FAILED,
    /** It will not run: a box before it failed, or the run stopped first. */
    NOT_RUN;

    public boolean ended() {
        return this == DONE || this == FAILED || this == NOT_RUN;
    }
}
