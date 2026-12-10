package com.conxist.workspaces.application;

import java.util.List;
import java.util.UUID;
import com.conxist.platform.CurrentPerson;
import com.conxist.platform.WorkspaceDirectory;

/**
 * Answers which workspaces exist and who belongs to them, for the switcher and for the platform's check of each
 * request. The switcher lists only the signed-in person's workspaces (ADR 0063).
 */
public final class ListWorkspaces implements WorkspaceDirectory {

    private final WorkspaceRepository workspaces;
    private final CurrentPerson person;

    public ListWorkspaces(WorkspaceRepository workspaces, CurrentPerson person) {
        this.workspaces = workspaces;
        this.person = person;
    }

    public List<WorkspaceView> list() {
        return person.signInOff() ? workspaces.findAll() : workspaces.findAllFor(person.id());
    }

    @Override
    public boolean exists(UUID workspaceId) {
        return workspaces.exists(workspaceId);
    }

    @Override
    public List<UUID> ids() {
        return workspaces.ids();
    }

    @Override
    public boolean isMember(UUID workspaceId, UUID personId) {
        return workspaces.isMember(workspaceId, personId);
    }
}
