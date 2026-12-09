package com.conxist.flows.domain;

import java.util.List;

/**
 * Whether a run was cut short by a restart (ADR 0056): it is STOPPED, and nothing ended it since it last started or
 * continued. A run a person stopped, or that ended by itself, ends with RUN_ENDED.
 */
public final class CutShort {

    private CutShort() {
    }

    /** @param events the run's whole log, in order */
    public static boolean of(RunStatus status, List<RunEvent> events) {
        if (status != RunStatus.STOPPED) {
            return false;
        }
        for (int i = events.size() - 1; i >= 0; i--) {
            switch (events.get(i).kind()) {
                case RUN_ENDED:
                    return false;
                case RUN_STARTED, RUN_CONTINUED, RUN_CUT_SHORT:
                    return true;
                default:
                    break;
            }
        }
        return false;
    }
}
