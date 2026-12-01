package com.conxist.flows.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.flows.domain.Flow;

public interface FlowRepository {

    /** Saves a new flow unless its workspace has another flow with the name (ignoring case). */
    boolean insertIfNameFree(Flow flow);

    /** Saves the flow only if it is still at {@code expectedRevision}; false when someone changed it first. */
    boolean update(Flow flow, long expectedRevision);

    Optional<Flow> find(UUID workspaceId, UUID flowId);

    /** Every flow of the workspace, the most recently changed first. */
    List<Flow> findAll(UUID workspaceId);

    /** Whether another flow of the workspace than {@code except} has the name, ignoring case. */
    boolean nameTaken(UUID workspaceId, String name, UUID except);

    /** Deletes the flow only if it is still at {@code expectedRevision}; false when it changed first or is gone. */
    boolean delete(UUID workspaceId, UUID flowId, long expectedRevision);
}
