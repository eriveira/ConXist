package com.conxist.flows.adapter.persistence;

import com.conxist.flows.application.FlowRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * A flow run still RUNNING when the API starts was cut short by a restart (ADR 0054): it becomes STOPPED, so the app
 * says so, the flow can run again, and a person can continue it from where it stopped (ADR 0056).
 */
@Component
class StopRunsCutShort {

    private static final Logger log = LoggerFactory.getLogger(StopRunsCutShort.class);

    private final FlowRunner runner;

    StopRunsCutShort(FlowRunner runner) {
        this.runner = runner;
    }

    @EventListener(ApplicationReadyEvent.class)
    void stopRunsCutShort() {
        int stopped = runner.markCutShort();
        if (stopped > 0) {
            log.info("{} flow runs were cut short by a restart and are marked stopped", stopped);
        }
    }
}
