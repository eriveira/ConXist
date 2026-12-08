package com.conxist.flows.domain;

/** Where a flow run is (ADR 0054). */
public enum RunStatus {
    RUNNING,
    /** Every box that could run did. */
    DONE,
    /** A box failed; the boxes after it did not run. */
    FAILED,
    /** A person stopped it, or ConXist restarted while it ran. */
    STOPPED
}
