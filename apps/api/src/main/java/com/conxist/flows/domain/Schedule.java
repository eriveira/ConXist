package com.conxist.flows.domain;

import java.time.LocalTime;
import java.util.Objects;

/**
 * How often a scheduled flow runs and at what time of day, in the workspace's time zone. Every hour runs at the
 * minute of {@code at}.
 */
public record Schedule(Repeats repeats, LocalTime at) {

    public enum Repeats {
        HOURLY, WEEKDAYS, DAILY, WEEKLY, MONTHLY
    }

    public static final Schedule WEEKDAYS_AT_NINE = new Schedule(Repeats.WEEKDAYS, LocalTime.of(9, 0));

    public Schedule {
        Objects.requireNonNull(repeats, "repeats");
        at = (at == null ? LocalTime.of(9, 0) : at).withSecond(0).withNano(0);
    }
}
