package com.conxist.workspaces.application;

import java.time.Clock;
import java.util.UUID;
import com.conxist.platform.UnownedWorkspaces;

/** Gives the workspaces that have no member to the first person who signs in (ADR 0063). */
public final class ClaimUnownedWorkspaces implements UnownedWorkspaces {

    private final WorkspaceRepository workspaces;
    private final Clock clock;

    public ClaimUnownedWorkspaces(WorkspaceRepository workspaces, Clock clock) {
        this.workspaces = workspaces;
        this.clock = clock;
    }

    @Override
    public int giveTo(UUID personId) {
        return workspaces.giveUnownedTo(personId, clock.instant());
    }
}
