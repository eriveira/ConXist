package com.conxist.flows.domain;

/**
 * A gate: the run stops here until a person approves what came in, edits it then approves, or rejects it (owner,
 * 2026-12-07; plan "Human gates in flows"). The person reads the answer, so it stays plain text (ADR 0023). For now a
 * gate is drawn and saved; it waits when flows run.
 *
 * @param name      what the person is asked to do, shown on the box and to the person
 * @param lookFor   what they should look for, shown to the person and never to a model; may be empty
 * @param waitHours how long the run waits for an answer before it stops there (never goes on by itself)
 */
public record GateSettings(String name, String lookFor, int waitHours) {

    public static final String DEFAULT_NAME = "Check the answer";
    public static final int MAX_NAME_LENGTH = 80;
    public static final int MAX_LOOK_FOR_LENGTH = 500;
    public static final int MIN_WAIT_HOURS = 1;
    public static final int MAX_WAIT_HOURS = 7 * 24;
    public static final int DEFAULT_WAIT_HOURS = 2 * 24;

    public static final GateSettings DEFAULT = new GateSettings(DEFAULT_NAME, "", DEFAULT_WAIT_HOURS);

    public GateSettings {
        name = name == null || name.isBlank() ? DEFAULT_NAME : name.strip();
        if (name.length() > MAX_NAME_LENGTH) {
            throw new InvalidFlow("gate-name-invalid", "Give the gate a name of up to " + MAX_NAME_LENGTH + " characters.");
        }
        lookFor = lookFor == null ? "" : lookFor.strip();
        if (lookFor.length() > MAX_LOOK_FOR_LENGTH) {
            throw new InvalidFlow("gate-look-for-invalid",
                    "Say what to look for in up to " + MAX_LOOK_FOR_LENGTH + " characters.");
        }
        if (waitHours == 0) {
            waitHours = DEFAULT_WAIT_HOURS;
        } else if (waitHours < MIN_WAIT_HOURS || waitHours > MAX_WAIT_HOURS) {
            throw new InvalidFlow("gate-wait-invalid", "A gate waits from 1 hour to 7 days.");
        }
    }
}
