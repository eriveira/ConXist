package com.conxist.testing;

import java.util.Map;

/** The drafts the fake models give when Tuga drafts (ADR 0029). */
final class FakeDrafts {

    private FakeDrafts() {
    }

    /** The draft tool's input: an agent's when the tool's description says agent, else a skill's. */
    static Map<String, Object> input(String toolDescription) {
        if (toolDescription.contains("agent")) {
            return Map.of(
                    "purpose", "Turns problems people describe in meetings into bug reports.",
                    "instructions", "1. Find each place where someone says something does not work.\n"
                            + "2. Write a short title, the steps, and the expected and actual result.\n"
                            + "3. If a detail was not said, write \"not said\".");
        }
        return Map.of(
                "description", "Use before filing a bug, to find an open issue about the same thing.",
                "instructions", "1. Pick 3 to 5 words that name what is broken.\n2. Search open issues with them.\n"
                        + "3. If one matches, give back its key instead of a new report.");
    }
}
