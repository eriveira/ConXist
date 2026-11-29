package com.conxist.connectors.application;

import java.time.Instant;
import java.util.List;

/**
 * Reads what Plaud's MCP tools answer (ADR 0029). Plaud wraps recording data in a block that marks it as untrusted;
 * what is inside stays data, shown to a person as plain text and never followed.
 */
public interface PlaudAnswers {

    /** {@code list_files}: the recordings on one page, newest first. */
    List<Meeting> meetings(String answer);

    /** {@code get_note}: the summaries and notes, as Plaud wrote them; empty when there are none yet. */
    List<Note> notes(String answer);

    /** {@code get_transcript}: one page of lines, or null while Plaud is still transcribing. */
    TranscriptPage transcript(String answer);

    /**
     * @param recordedAt when it was recorded, or null when Plaud gives no date ConXist can read
     * @param durationMillis how long, or null
     */
    record Meeting(String id, String title, Instant recordedAt, Long durationMillis) {
    }

    record Note(String title, String text) {
    }

    /** @param next the cursor for the next page, or null at the end */
    record TranscriptPage(List<Line> lines, String next) {
    }

    record Line(String speaker, long startMillis, String text) {
    }
}
