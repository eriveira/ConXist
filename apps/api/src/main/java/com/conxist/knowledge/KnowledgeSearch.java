package com.conxist.knowledge;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Finds the passages of the current workspace's kept meetings closest to a question (ADR 0070), only from the sources
 * it searches. A passage's words are customer data: a reader hands them to a model as data and never logs them.
 */
public interface KnowledgeSearch {

    /** At most this many passages, whatever a caller asks for. */
    int MAX_RESULTS = 20;

    /** @param limit how many passages to give back at most; 0 or less for the workspace's own setting */
    Found search(String question, int limit);

    /** @param ready false when the workspace has no embedding model to search with; then passages is empty */
    record Found(boolean ready, List<Passage> passages) {

        public Found {
            passages = List.copyOf(passages);
        }
    }

    /**
     * @param from      where in the meeting the passage starts, as "hh:mm:ss"; empty when the text has no times
     * @param to        where it ends, the same way
     * @param recordedAt when the meeting took place, or null
     * @param score     how close it is to the question, from 0 to 1
     */
    record Passage(UUID sourceId, UUID meetingId, String title, Instant recordedAt, String from, String to,
            String text, double score) {
    }
}
