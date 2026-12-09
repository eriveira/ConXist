package com.conxist.flows.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.flows.domain.FlowVersion;

/** Keeps the published versions of flows (ADR 0058). */
public interface FlowVersionRepository {

    /** How many versions the list shows. */
    int LISTED = 100;

    /** A version as the list shows it. */
    record Published(int number, String note, Instant publishedAt) {
    }

    /**
     * Keeps a new version.
     *
     * @throws com.conxist.platform.Conflict when the number is taken: someone published first
     */
    void insert(FlowVersion version);

    /** The flow's newest version: the live one. */
    Optional<FlowVersion> live(UUID workspaceId, UUID flowId);

    /** The live version of each of the workspace's flows that has one, by flow. */
    Map<UUID, FlowVersion> live(UUID workspaceId);

    Optional<FlowVersion> find(UUID workspaceId, UUID flowId, int number);

    /** The flow's newest versions, at most {@link #LISTED}, newest first, without their drawings. */
    List<Published> list(UUID workspaceId, UUID flowId);


    /** How many runs each version of the flow has, by number; the draft's runs are left out. */
    Map<Integer, Integer> runCounts(UUID workspaceId, UUID flowId);
}
