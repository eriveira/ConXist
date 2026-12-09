package com.conxist.flows.adapter.schedule;

import com.conxist.flows.application.RunFlows;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Once a minute, stops waiting at the gates whose time ran out, and lets each run with a gate answered go on (ADR
 * 0059). A gate never approves by itself. The first check after a start also picks up a run whose answer a restart
 * kept from going on.
 */
@Component
class GateClock {

    private static final Logger log = LoggerFactory.getLogger(GateClock.class);

    private final RunFlows runFlows;

    GateClock(RunFlows runFlows) {
        this.runFlows = runFlows;
    }

    @Scheduled(initialDelayString = "${conxist.flows.gate-clock:PT1M}", fixedDelayString = "${conxist.flows.gate-clock:PT1M}")
    void check() {
        try {
            int picked = runFlows.goOnAnswered();
            if (picked > 0) {
                log.info("{} flow runs go on after a gate was answered or ran out of time", picked);
            }
        } catch (RuntimeException failure) {
            log.error("Checking flow gates failed: {}", failure.getClass().getSimpleName());
        }
    }
}
