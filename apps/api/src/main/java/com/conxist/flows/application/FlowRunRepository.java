package com.conxist.flows.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.FlowRun;
import com.conxist.flows.domain.GateCheck;
import com.conxist.flows.domain.RunEvent;
import com.conxist.flows.domain.RunStatus;

/** Keeps flow runs (ADR 0054). What came from customer data is sealed by the adapter. */
public interface FlowRunRepository {

    void insert(FlowRun run, List<BoxRun> boxes);

    void saveBox(UUID runId, BoxRun box);

    void addEvent(UUID runId, RunEvent event);

    void ranOn(UUID runId, String ranOn);

    void end(UUID runId, RunStatus status, Instant at);

    Optional<FlowRun> find(UUID workspaceId, UUID flowId, UUID runId);

    /** The flow's runs, newest first, at most {@code max}. */
    List<FlowRun> list(UUID workspaceId, UUID flowId, int max);

    List<BoxRun> boxes(UUID runId);

    /** The run's log lines after {@code afterSeq}, in order. */
    List<RunEvent> events(UUID runId, int afterSeq);

    /** The flow's run that is running or waiting at a gate now, if any: one at a time (ADR 0059). */
    Optional<RunStatus> busy(UUID workspaceId, UUID flowId);

    /** The runs still RUNNING, in every workspace: at startup, ConXist restarted under them. */
    List<UUID> runningIds();

    /**
     * Sets a STOPPED run of the workspace RUNNING again, to continue it (ADR 0056). Only one request wins.
     *
     * @throws com.conxist.platform.Conflict when it is no longer STOPPED, or another run of its flow is running
     */
    void reopen(UUID workspaceId, UUID runId);

    /**
     * Marks one run still RUNNING as STOPPED, its unfinished boxes NOT_RUN and its gates still asking CANCELLED; false
     * when it was not running.
     */
    boolean stopRunning(UUID runId, Instant at);

    /** A RUNNING run waits for a person: nothing runs until a gate is answered (ADR 0059). */
    void park(UUID runId, Instant at);

    /**
     * Sets a WAITING run RUNNING again and adds how long it waited. Only one request wins: false when it no longer
     * waits.
     */
    boolean wake(UUID runId, Instant at);

    /** A gate of the run asks a person until {@code until}; a gate asked before, in a run cut short, asks again. */
    void ask(UUID runId, UUID workspaceId, String boxId, Instant at, Instant until);

    /**
     * Answers a gate still asking. Only one answer wins: false when it was answered, ran out of time or was cancelled
     * first.
     *
     * @param answer the text edited before approving, or null; sealed
     * @param reason why it was rejected, or null; sealed
     */
    boolean decide(UUID runId, String boxId, GateCheck.Decision decision, String answer, String reason, Instant at);

    /** Cancels the run's gates still asking: the run stopped. */
    void cancelGates(UUID runId, Instant at);

    List<GateCheck> gates(UUID runId);

    /** The workspace's gates asking a person, oldest first, in runs still running or waiting. */
    List<AskingGate> asking(UUID workspaceId);

    /**
     * In every workspace: marks EXPIRED the gates whose time ran out, and returns the runs with a gate answered that
     * has not gone on yet, waiting or running, so each goes on.
     */
    List<AskingGate> answeredOrExpired(Instant now);

    /** Removes the workspace's runs that started before {@code before}. */
    int deleteStartedBefore(UUID workspaceId, Instant before);

    /** A gate asking, or answered, in a run of a flow. */
    record AskingGate(UUID workspaceId, UUID flowId, UUID runId, String boxId, Instant askedAt, Instant waitsUntil) {
    }
}
