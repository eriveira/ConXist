package com.conxist.flows.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.FlowRun;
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

    /** Marks one run still RUNNING as STOPPED, and its unfinished boxes NOT_RUN; false when it was not running. */
    boolean stopRunning(UUID runId, Instant at);

    /** A RUNNING run waits for a person: nothing runs until a gate is answered (ADR 0059). */
    void park(UUID runId, Instant at);

    /**
     * Sets a WAITING run RUNNING again and adds how long it waited. Only one request wins: false when it no longer
     * waits.
     */
    boolean wake(UUID runId, Instant at);

    /** Removes the workspace's runs that started before {@code before}. */
    int deleteStartedBefore(UUID workspaceId, Instant before);
}
