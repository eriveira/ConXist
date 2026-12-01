package com.conxist.flows.domain;

import com.conxist.platform.RuleViolation;

/** A flow that breaks a rule every saved flow keeps. The code starts with {@code flow.}. */
public class InvalidFlow extends RuleViolation {

    public InvalidFlow(String code, String userMessage) {
        super("flow." + code, userMessage);
    }
}
