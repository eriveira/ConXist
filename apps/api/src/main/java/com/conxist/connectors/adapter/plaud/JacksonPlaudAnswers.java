package com.conxist.connectors.adapter.plaud;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import com.conxist.connectors.application.PlaudAnswers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plaud's MCP answers as its published server gives them (the same shapes the capture module reads for a Plaud
 * account). Recording data comes inside an {@code <untrusted-user-data-...>} block; a plain sentence instead means
 * there is nothing yet (no notes, still transcribing).
 */
public final class JacksonPlaudAnswers implements PlaudAnswers {

    private static final Pattern FILE_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern WRAPPER_OPEN = Pattern.compile("<untrusted-user-data-[0-9a-f]+[^>]*>\\r?\\n");
    private static final String WRAPPER = "<untrusted-user-data-";
    private final JsonMapper json = JsonMapper.builder().build();

    @Override
    public List<Meeting> meetings(String answer) {
        List<Meeting> meetings = new ArrayList<>();
        for (JsonNode file : parse(answer).path("data")) {
            String id = file.path("id").asString("");
            if (FILE_ID.matcher(id).matches()) {
                JsonNode duration = file.path("duration");
                meetings.add(new Meeting(id, file.path("name").asString(""), recordedAt(file),
                        duration.isNumber() && duration.asLong() > 0 ? duration.asLong() : null));
            }
        }
        return meetings;
    }

    @Override
    public List<Note> notes(String answer) {
        if (!answer.contains(WRAPPER)) {
            return List.of();
        }
        List<Note> notes = new ArrayList<>();
        for (JsonNode note : parse(answer)) {
            String text = note.path("data_content").asString("");
            if (!text.isBlank()) {
                notes.add(new Note(note.path("data_title").asString(""), text));
            }
        }
        return notes;
    }

    @Override
    public TranscriptPage transcript(String answer) {
        if (!answer.contains(WRAPPER)) {
            return null;
        }
        JsonNode page = parse(answer);
        List<Line> lines = new ArrayList<>();
        for (JsonNode segment : page.path("segments")) {
            lines.add(new Line(segment.path("speaker").asString(""), segment.path("start_time").asLong(0),
                    segment.path("content").asString("")));
        }
        String next = page.path("next_cursor").asString("");
        return new TranscriptPage(lines, next.isEmpty() ? null : next);
    }

    private JsonNode parse(String answer) {
        return json.readTree(unwrap(answer));
    }

    /** The JSON inside Plaud's block, up to the last closing tag, so a tag written inside a recording can't cut it. */
    static String unwrap(String text) {
        var open = WRAPPER_OPEN.matcher(text);
        if (!open.find()) {
            return text;
        }
        int end = text.lastIndexOf("</" + WRAPPER.substring(1));
        return text.substring(open.end(), end > open.end() ? end : text.length());
    }

    /** Plaud gives the start as a local date-time without a zone; it is read as UTC. */
    private static Instant recordedAt(JsonNode file) {
        String value = file.path("start_at").asString(file.path("created_at").asString(""));
        try {
            return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }
}
