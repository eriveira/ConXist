package com.conxist.connectors;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads a connection that plays Source live, for a flow that runs on it (ADR 0054): its newest meeting with the
 * transcript as text. Nothing is kept here. The text is customer data: hand it to a model as data, never log it.
 */
public interface LiveMeetings {

    /** The most characters of one transcript read. */
    int MAX_CHARACTERS = 150_000;

    /**
     * The newest meeting of the connection, in the current workspace; empty when it has none yet.
     *
     * @throws com.conxist.platform.NotFound when the connection is gone
     * @throws com.conxist.platform.Conflict when it can't be read now (not a source, a tool not allowed, a sign-in
     *                                       needed, or the transcript is not ready), with a stable code
     */
    Optional<Meeting> newest(UUID connectionId);

    /** @param text the transcript, one line per speaker turn, cut at {@link #MAX_CHARACTERS} */
    record Meeting(String id, String title, Instant recordedAt, String text) {
    }
}
