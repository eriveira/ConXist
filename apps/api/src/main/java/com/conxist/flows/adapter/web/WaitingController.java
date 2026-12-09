package com.conxist.flows.adapter.web;

import java.util.List;
import com.conxist.flows.application.RunFlows;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The workspace's gates asking a person: the Waiting for approval list and the Flows menu's count (ADR 0059). */
@RestController
class WaitingController {

    private final RunFlows runFlows;

    WaitingController(RunFlows runFlows) {
        this.runFlows = runFlows;
    }

    @GetMapping("/api/flows/waiting")
    List<RunFlows.Waiting> waiting() {
        return runFlows.waiting();
    }
}
