package com.conxist.connectors.application;

import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.domain.StorageConnection;

/** A workspace's storage connection (ADR 0033), one at most, with its secret sealed. */
public interface StorageRepository {

    Optional<StorageConnection> find(UUID workspaceId);

    /** The secret access key, opened; empty when the connection is gone. */
    Optional<String> secret(UUID workspaceId, UUID connectionId);

    /**
     * Saves it as the workspace's only storage. With {@code replace} it takes the place of one before; without, it is
     * saved only while the workspace has none, else false.
     */
    boolean save(StorageConnection connection, String secret, boolean replace);

    /** Records a passed check on this connection only; false when it was switched or disconnected meanwhile. */
    boolean markChecked(UUID workspaceId, UUID connectionId, java.time.Instant at);

    boolean delete(UUID workspaceId);
}
