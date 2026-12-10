package com.conxist.platform;

import java.util.UUID;

/**
 * Whether the signed-in person may act for a workspace (ADR 0063). A sign-in to an outside service comes back with only
 * its state, which names a workspace: this keeps someone else's state from saving the person's account into a
 * workspace that isn't theirs.
 */
public interface WorkspaceAccess {

    boolean mayAct(UUID workspaceId);
}
