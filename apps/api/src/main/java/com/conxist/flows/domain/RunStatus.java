package com.conxist.flows.domain;

/** Where a flow run is (ADR 0054). */
public enum RunStatus {
    RUNNING,
    /**
     * Nothing runs: the run waits at one or more gates for a person (ADR 0059). No thread waits with it, and it outlives
     * a restart.
     */
    WAITING,
    /** Every box that could run did. */
    DONE,
    /** A box failed; the boxes after it did not run. */
    FAILED,
    /** A person stopped it, ConXist restarted while it ran, or a gate was rejected or not answered in time. */
    STOPPED
}
