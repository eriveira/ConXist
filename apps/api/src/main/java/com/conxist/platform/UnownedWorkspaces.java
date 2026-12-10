package com.conxist.platform;

import java.util.UUID;

/**
 * Hands the workspaces nobody owns to a person: the workspaces made before sign-in existed go to the first person who
 * signs in (ADR 0063). The workspaces module answers.
 */
public interface UnownedWorkspaces {

    /** Makes the person the owner of every workspace that has no member, and says how many that was. */
    int giveTo(UUID personId);
}
