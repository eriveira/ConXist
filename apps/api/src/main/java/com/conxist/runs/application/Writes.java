package com.conxist.runs.application;

import java.util.ArrayList;
import java.util.List;
import com.conxist.connectors.AgentFiles;

/**
 * What one run may still write to the workspace's storage (ADR 0037); each run has its own. In Tuga's run, the
 * changes it proposes count as writes (ADR 0041).
 */
final class Writes {

    private final long maxBytes;
    private int left;
    private final List<AgentFiles.Change> proposed = new ArrayList<>();

    Writes(long maxBytes, int left) {
        this.maxBytes = maxBytes;
        this.left = left;
    }

    long maxBytes() {
        return maxBytes;
    }

    synchronized int left() {
        return left;
    }

    synchronized void wrote() {
        left = Math.max(0, left - 1);
    }

    synchronized void proposed(AgentFiles.Change change) {
        proposed.add(change);
        wrote();
    }

    /** The changes Tuga proposed in this run, in order. */
    synchronized List<AgentFiles.Change> proposals() {
        return List.copyOf(proposed);
    }
}
