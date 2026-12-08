package com.conxist.platform;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The workspace that work running outside a request acts for, such as a flow run that a request started (ADR 0054).
 * {@link CurrentWorkspace} answers with it while {@link #run} is on the stack; only server code sets it, always with
 * the id of the workspace the request that started the work named, so the work stays inside that workspace.
 */
public final class WorkspaceScope {

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private WorkspaceScope() {
    }

    /** Runs {@code work} on this thread as the workspace {@code workspaceId}, then forgets it. */
    public static <T> T run(UUID workspaceId, Supplier<T> work) {
        if (workspaceId == null) {
            throw new IllegalArgumentException("A workspace is needed");
        }
        UUID before = CURRENT.get();
        CURRENT.set(workspaceId);
        try {
            return work.get();
        } finally {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        }
    }

    public static void run(UUID workspaceId, Runnable work) {
        run(workspaceId, () -> {
            work.run();
            return null;
        });
    }

    /** The workspace set by {@link #run} on this thread, if any. */
    public static Optional<UUID> current() {
        return Optional.ofNullable(CURRENT.get());
    }
}
