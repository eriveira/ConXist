package com.conxist.connectors.domain;

import com.conxist.platform.RuleViolation;

/** A storage connection's details broke a rule (ADR 0033); the code starts with {@code storage.}. */
public class InvalidStorage extends RuleViolation {

    public InvalidStorage(String code, String userMessage) {
        super("storage." + code, userMessage);
    }
}
