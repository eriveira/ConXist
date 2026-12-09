package com.conxist.flows.adapter.persistence;

import java.time.Clock;
import com.conxist.flows.application.FlowRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * A flow run still RUNNING when the API starts was cut short by a restart (ADR 0054): it becomes STOPPED, so the app
 * says so and the flow can run again. Continuing from where it stopped comes later.
 */
@Component
class StopRunsCutShort {

    private static final Logger log = LoggerFactory.getLogger(StopRunsCutShort.class);

    private final FlowRunRepository runs;
    private final Clock clock;

    StopRunsCutShort(FlowRunRepository runs, Clock clock) {
        this.runs = runs;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    void stopRunsCutShort() {
        int stopped = runs.stopAllRunning(clock.instant());
        if (stopped > 0) {
            log.info("{} flow runs were cut short by a restart and are marked stopped", stopped);
        }
    }
}
