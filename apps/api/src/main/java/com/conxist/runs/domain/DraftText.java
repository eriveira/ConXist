package com.conxist.runs.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** Reading the fields of a drafted answer: text as people will see it, within the limits a draft must keep. */
final class DraftText {

    /**
     * Characters that do not show on screen but a model still reads (as SkillDefinition strips them): a draft becomes
     * prompt text, so what a person reviews must be all there is.
     */
    private static final Pattern HIDDEN =
            Pattern.compile("[\\u00AD\\u061C\\u180E\\u200B\\u200C\\u200E\\u200F\\u202A-\\u202E\\u2060-\\u2064\\u2066-\\u2069\\uFE00-\\uFE0F\\uFEFF"
                    + "\\x{E0000}-\\x{E007F}\\x{E0100}-\\x{E01EF}]");

    private DraftText() {
    }

    /** A field that must be there, at most {@code max} characters as people count them. */
    static String required(Map<String, Object> input, String field, int max) {
        String value = text(input.get(field));
        if (value.isEmpty()) {
            throw new UnusableDraft("\"" + field + "\" is empty.");
        }
        if (value.codePointCount(0, value.length()) > max) {
            throw new UnusableDraft("\"" + field + "\" is longer than " + max + " characters.");
        }
        return value;
    }

    /** A value as text, without hidden characters, NULs or the spaces around it; anything but text is empty. */
    static String text(Object value) {
        if (!(value instanceof String text)) {
            return "";
        }
        return HIDDEN.matcher(text.replace("\0", "").replace("\r\n", "\n")).replaceAll("").strip();
    }

    /** The objects of a list field, leaving out anything else; a missing field is an empty list. */
    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> objects(Map<String, Object> input, String field) {
        List<Map<String, Object>> objects = new ArrayList<>();
        if (input.get(field) instanceof List<?> list) {
            list.stream().filter(Map.class::isInstance).forEach(item -> objects.add((Map<String, Object>) item));
        }
        return objects;
    }

    /** The value as an id, or null when it is not one. */
    static UUID uuid(Object value) {
        try {
            return UUID.fromString(text(value));
        } catch (IllegalArgumentException notAnId) {
            return null;
        }
    }

    /** The text cut to {@code max} characters as people count them. */
    static String cut(String text, int max) {
        return text.codePointCount(0, text.length()) <= max ? text : text.substring(0, text.offsetByCodePoints(0, max));
    }
}
