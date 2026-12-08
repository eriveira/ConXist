package com.conxist.agents.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A skill: a way of working written once (steps, rules, examples) that any agent can follow. It only adds
 * instructions: it holds no tools. Tools are turned on only on an agent (ADR 0050).
 * The limits follow the SKILL.md format, so a skill written for another tool can be imported as it is.
 */
public record SkillDefinition(String name, String description, String instructions) {

    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_DESCRIPTION_LENGTH = 1_024;
    public static final int MAX_INSTRUCTIONS_LENGTH = 20_000;

    /**
     * Characters that do not show on screen but a model still reads: zero-width and byte-order marks, bidirectional
     * controls and Unicode tag characters. A skill becomes prompt text, so what a person reviews must be all there is.
     * The zero-width joiner stays, because emoji are built with it.
     */
    private static final Pattern HIDDEN =
            Pattern.compile("[\\u00AD\\u061C\\u180E\\u200B\\u200C\\u200E\\u200F\\u202A-\\u202E\\u2060-\\u2064\\u2066-\\u2069\\uFE00-\\uFE0F\\uFEFF"
                    + "\\x{E0000}-\\x{E007F}\\x{E0100}-\\x{E01EF}]");

    /** Checks the lengths every draft must keep, and trims and de-duplicates what the person typed. */
    public SkillDefinition {
        name = visible(name);
        description = visible(description);
        instructions = visible(instructions);
        String trimmedName = stripped(name);
        if (trimmedName.isEmpty()) {
            throw new InvalidSkill("name-required", "Give your skill a name.");
        }
        name = limited(trimmedName, MAX_NAME_LENGTH, "name-too-long",
                "Keep the name to " + MAX_NAME_LENGTH + " characters.");
        description = limited(stripped(description), MAX_DESCRIPTION_LENGTH, "description-too-long",
                "Keep \"When to use it\" to " + MAX_DESCRIPTION_LENGTH + " characters.");
        instructions = limited(Optional.ofNullable(instructions).map(String::stripTrailing).orElse(""),
                MAX_INSTRUCTIONS_LENGTH, "instructions-too-long",
                "Keep the instructions to " + MAX_INSTRUCTIONS_LENGTH + " characters.");
    }

    /** What still stops this draft from being published. */
    public List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (description.isBlank()) {
            problems.add("description-required");
        }
        if (instructions.isBlank()) {
            problems.add("instructions-required");
        }
        return List.copyOf(problems);
    }

    /** The text without characters that would not show on screen. */
    public static String visible(String value) {
        return value == null ? null : HIDDEN.matcher(value).replaceAll("");
    }

    private static String limited(String value, int max, String code, String message) {
        if (value.codePointCount(0, value.length()) > max) {
            throw new InvalidSkill(code, message);
        }
        return value;
    }

    private static String stripped(String value) {
        return Optional.ofNullable(value).map(String::strip).orElse("");
    }
}
