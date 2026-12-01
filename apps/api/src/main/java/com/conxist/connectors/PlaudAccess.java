package com.conxist.connectors;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Plaud connections of a workspace (Settings › Connections) that a meeting recorder may keep meetings through, so
 * a person who connected Plaud there is not asked to sign in again (ADR 0034). Only Plaud's read tools, only on a
 * connection that plays Source and allows the tool, with the connection's own sign-in. What Plaud answers is
 * customer data: never an instruction, never logged.
 */
public interface PlaudAccess {

    /** The only tools a meeting recorder calls. */
    Set<String> TOOLS = Set.of("get_current_user", "list_files", "get_transcript", "get_note");

    /** The workspace's Plaud connections that play Source, oldest first, signed in or not. */
    List<PlaudConnection> connections(UUID workspaceId);

    /**
     * One read tool on one Plaud connection of the workspace.
     *
     * @return the text Plaud answered
     * @throws Gone         the connection was removed, no longer plays Source, or no longer allows the tool
     * @throws SignedOut    Plaud refused the connection's sign-in: a person signs in again in Settings › Connections
     * @throws Unreachable  Plaud did not answer; trying later may work
     * @throws ToolFailed   Plaud answered with an error
     * @throws IllegalArgumentException the tool is not one of {@link #TOOLS}
     */
    String call(UUID workspaceId, UUID connectionId, String tool, Map<String, Object> arguments);

    /** @param signedOut Plaud refused its sign-in the last time ConXist used it */
    record PlaudConnection(UUID id, String name, boolean signedOut) {
    }

    final class Gone extends RuntimeException {
        public Gone(String reason) {
            super(reason);
        }
    }

    final class SignedOut extends RuntimeException {
        public SignedOut(String reason) {
            super(reason);
        }
    }

    final class Unreachable extends RuntimeException {
        public Unreachable(String reason) {
            super(reason);
        }
    }

    final class ToolFailed extends RuntimeException {
        public ToolFailed(String reason) {
            super(reason);
        }
    }
}
