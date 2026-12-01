package com.conxist.flows.domain;

import java.time.LocalDate;
import java.util.UUID;

/**
 * What a start box is set to. Only the settings of its {@code on} are kept: a source for MEETING_KEPT (none means
 * any source), a folder for FILE_LANDS, a schedule for SCHEDULE. Every start may end on a date: {@code until} is the
 * last day it runs, and none means no end.
 *
 * @param folder relative to the workspace's storage folder, ending in {@code /}; null until one is picked
 */
public record StartSettings(StartOn on, UUID sourceId, String folder, Schedule schedule, LocalDate until) {

    public static final StartSettings BY_HAND = of(StartOn.BY_HAND);

    public StartSettings {
        on = on == null ? StartOn.BY_HAND : on;
        sourceId = on == StartOn.MEETING_KEPT ? sourceId : null;
        folder = on == StartOn.FILE_LANDS ? Folders.optional(folder) : null;
        schedule = on == StartOn.SCHEDULE ? (schedule == null ? Schedule.WEEKDAYS_AT_NINE : schedule) : null;
    }

    /** The settings a start of this kind begins with. */
    public static StartSettings of(StartOn on) {
        return new StartSettings(on, null, null, null, null);
    }
}
