package com.conxist.flows.domain;

/** When a flow runs: a meeting is kept, a file lands in a folder, on a schedule, or when a person presses Run. */
public enum StartOn {
    MEETING_KEPT, FILE_LANDS, SCHEDULE, BY_HAND
}
