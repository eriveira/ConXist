package com.conxist.flows.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.flows.domain.GateCheck;

/** Keeps what each gate of a run asked a person and how it was answered (ADR 0059, V42). Edits and reasons are sealed. */
public interface GateChecks {

    /** A gate of the run asks a person until {@code until}; a gate asked before, in a run cut short, asks again. */
    void ask(UUID runId, UUID workspaceId, String boxId, Instant at, Instant until);

    /**
     * A person answers a gate of the workspace. Only one answer wins, and only in time: false when it was answered, ran
     * out of time or was cancelled first, when its run no longer goes on, or when the gate no longer asks.
     *
     * @param answer the text edited before approving, or null; sealed
     * @param reason why it was rejected, or null; sealed
     */
    boolean decide(UUID workspaceId, UUID runId, String boxId, GateCheck.Decision decision, String answer, String reason,
            Instant at);

    /** Cancels the run's gates still asking: the run stopped, or a restart cut it short. Answers already given stay. */
    void cancelPending(UUID runId, Instant at);

    /** The run's gates that asked, oldest first. */
    List<GateCheck> of(UUID runId);

    /** The workspace's gates asking a person and still in time, oldest first, in runs still running or waiting. */
    List<AskingGate> asking(UUID workspaceId, Instant now);

    /**
     * In every workspace: marks EXPIRED the gates whose time ran out, and returns the runs with a gate answered that
     * has not gone on yet, waiting or running, so each goes on.
     */
    List<AskingGate> answeredOrExpired(Instant now);

    /** A gate asking, or answered, in a run of a flow. */
    record AskingGate(UUID workspaceId, UUID flowId, UUID runId, String boxId, Instant askedAt, Instant waitsUntil) {
    }
}
