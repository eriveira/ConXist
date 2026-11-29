package com.conxist.runs.domain;

/** The model's answer can't be used as a draft (ADR 0029); the message says why, in words the model is told. */
public final class UnusableDraft extends RuntimeException {

    public UnusableDraft(String message) {
        super(message);
    }
}
