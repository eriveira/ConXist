package com.conxist.flows.domain;

import java.time.LocalDate;

/**
 * When a flow runs, set once for the whole flow (owner, 2026-12-01): on each new meeting or file its sources get, on
 * a schedule, or only when a person presses Run. {@code until} is the last day it runs; none means no end.
 */
public record FlowRuns(On on, Schedule schedule, LocalDate until) {

    public enum On {
        NEW_ITEMS, SCHEDULE, BY_HAND
    }

    public static final FlowRuns NEW_ITEMS = new FlowRuns(On.NEW_ITEMS, null, null);

    public FlowRuns {
        on = on == null ? On.NEW_ITEMS : on;
        schedule = on == On.SCHEDULE ? (schedule == null ? Schedule.WEEKDAYS_AT_NINE : schedule) : null;
    }
}
