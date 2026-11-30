package com.conxist.connectors.application;

import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.WorkspaceStorage;
import com.conxist.connectors.domain.StorageConnection;

/**
 * Where a workspace keeps its files: the bucket it connected (ADR 0033), else ConXist's own storage (ADR 0039), which
 * works the same way. Every call of the explorer and of {@link WorkspaceStorage} reaches its files through a
 * {@link Place}.
 */
public final class StoragePlaces {

    /** What people read for ConXist's own storage. */
    public static final String CONXIST_PLACE = "ConXist";
    private static final ObjectStore.Bucket CONXIST_BUCKET = new ObjectStore.Bucket("conxist", "conxist", "", "");

    private final StorageRepository connections;
    private final ObjectStore buckets;
    private final ObjectStore conxist;

    public StoragePlaces(StorageRepository connections, ObjectStore buckets, ObjectStore conxist) {
        this.connections = connections;
        this.buckets = buckets;
        this.conxist = conxist;
    }

    /**
     * A workspace's files and the store that holds them. {@code connection} is null for ConXist's own storage, whose
     * keys and references are the path itself ({@code {workspace}/...}), as Capture's uploads were always kept.
     */
    public record Place(UUID workspaceId, StorageConnection connection, ObjectStore store, ObjectStore.Bucket bucket) {

        public boolean connected() {
            return connection != null;
        }

        /** The object's key for a path inside the workspace's own folder. */
        public String key(String path) {
            String full = workspaceId + "/" + path;
            return connection == null ? full : connection.objectKey(full);
        }

        /** The reference a document keeps to the file at a path inside the workspace's own folder. */
        public String reference(String path) {
            String full = workspaceId + "/" + path;
            return connection == null ? full : WorkspaceStorage.reference(connection.id(), full);
        }

        /** Where the files are, as people read it: the bucket and folder, or ConXist. */
        public String label() {
            return connection == null ? CONXIST_PLACE : connection.place();
        }

        /** For logs: the connection's id, or {@code conxist}. */
        public String name() {
            return connection == null ? "conxist" : connection.id().toString();
        }
    }

    /** The workspace's place: its bucket, or ConXist's own storage. */
    public Place of(UUID workspaceId) {
        return connected(workspaceId).orElseGet(() -> conxist(workspaceId));
    }

    /** The workspace's bucket, with its key, when it connected one. */
    public Optional<Place> connected(UUID workspaceId) {
        return connections.find(workspaceId).map(connection -> new Place(workspaceId, connection, buckets,
                ManageStorage.bucket(connection, connections.secret(workspaceId, connection.id())
                        .orElseThrow(ManageStorage.StorageGone::new))));
    }

    /** ConXist's own storage of a workspace. */
    public Place conxist(UUID workspaceId) {
        return new Place(workspaceId, null, conxist, CONXIST_BUCKET);
    }
}
