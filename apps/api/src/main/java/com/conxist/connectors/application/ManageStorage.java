package com.conxist.connectors.application;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.agents.AgentBriefs;
import com.conxist.connectors.WorkspaceStorage;
import com.conxist.connectors.domain.InvalidStorage;
import com.conxist.connectors.domain.StorageConnection;
import com.conxist.connectors.domain.StoragePath;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A workspace's storage (ADR 0033): connect a Cloudflare R2 bucket after a test that writes, reads and removes a file
 * in its folder, switch to another one (earlier files stay where they are), disconnect. Then new uploads go there,
 * through {@link WorkspaceStorage}.
 */
public final class ManageStorage implements WorkspaceStorage {

    private static final Logger log = LoggerFactory.getLogger(ManageStorage.class);
    private static final String R2 = "r2";
    private static final byte[] CHECK = "ConXist checks it can write, read and remove a file here.".getBytes(StandardCharsets.UTF_8);

    private final StorageRepository connections;
    private final ObjectStore objects;
    private final CurrentWorkspace workspace;
    private final Clock clock;
    private final AgentBriefs agents;
    private final StoragePlaces places;

    public ManageStorage(StorageRepository connections, ObjectStore objects, CurrentWorkspace workspace, Clock clock,
            AgentBriefs agents, StoragePlaces places) {
        this.agents = agents;
        this.places = places;
        this.connections = connections;
        this.objects = objects;
        this.workspace = workspace;
        this.clock = clock;
    }

    /** What a person typed to connect R2. */
    public record R2Form(String accountId, String bucket, String folder, String accessKeyId, String secret) {

        @Override
        public String toString() {
            return "R2Form[" + accountId + "/" + bucket + "/" + folder + "]";
        }
    }

    /**
     * The workspace's storage as the app shows it: never the secret or the access key ID, only the last 4 characters
     * of each (owner, 2026-11-29).
     */
    public record StorageView(UUID id, String kind, String name, String accountId, String bucket, String folder,
            String place, String accessKeyEnding, String keyEnding, Instant addedAt, Instant checkedAt) {

        static StorageView of(StorageConnection connection) {
            return new StorageView(connection.id(), "R2", "Cloudflare R2", connection.accountId(), connection.bucket(),
                    connection.folder(), connection.place(), ending(connection.accessKeyId()), connection.secretEnding(),
                    connection.addedAt(), connection.checkedAt());
        }

        private static String ending(String value) {
            return value.length() <= 4 ? value : value.substring(value.length() - 4);
        }
    }

    public Optional<StorageView> current() {
        return connections.find(workspace.id()).map(StorageView::of);
    }

    /** The buckets a key can see, newest first; {@code listed} is false when the key opens one bucket and can't list. */
    public record BucketChoice(boolean listed, List<ObjectStore.BucketInfo> buckets) {

        public BucketChoice {
            buckets = List.copyOf(buckets);
        }
    }

    /**
     * Checks a key before a bucket is picked (owner, 2026-11-29) and lists the buckets it can see. A key Cloudflare
     * doesn't know is refused; a key for one bucket is fine and lists none, and the person types its name.
     */
    public BucketChoice buckets(String accountId, String accessKeyId, String secret) {
        StorageConnection.R2Key key = StorageConnection.r2Key(accountId, accessKeyId, secret);
        try {
            List<ObjectStore.BucketInfo> found = objects.buckets(new ObjectStore.Bucket(key.accountId(), "",
                    key.accessKeyId(), key.secret()));
            return new BucketChoice(true, found.stream().sorted(java.util.Comparator.comparing(
                    ObjectStore.BucketInfo::createdAt, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                    .toList());
        } catch (ObjectStore.Failure failure) {
            if (failure.reason() == ObjectStore.Failure.Reason.DENIED) {
                return new BucketChoice(false, List.of());
            }
            log.info("Storage key check for workspace {} failed: {}", workspace.id(), failure.reason());
            throw refusal(failure);
        }
    }

    /** Checks that a key reaches a bucket by name, before its folder is picked; saves nothing. */
    public void reach(String accountId, String accessKeyId, String secret, String bucket) {
        StorageConnection.R2Key key = StorageConnection.r2Key(accountId, accessKeyId, secret);
        String name = StorageConnection.bucketName(bucket);
        try {
            objects.reach(new ObjectStore.Bucket(key.accountId(), name, key.accessKeyId(), key.secret()));
        } catch (ObjectStore.Failure failure) {
            log.info("Storage bucket check for workspace {} failed: {}", workspace.id(), failure.reason());
            throw refusal(failure);
        }
    }

    private static InvalidStorage refusal(ObjectStore.Failure failure) {
        return new InvalidStorage(R2 + "-" + failure.reason().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
                failure.getMessage());
    }

    /** Checks the bucket without saving anything: writes, reads and removes a test file in its folder. */
    public void check(R2Form form) {
        StorageConnection candidate = candidate(form);
        test(candidate, form.secret());
    }

    /**
     * Connects R2 after the same check. A workspace that has storage switches only when the person says so
     * ({@code replace}); new uploads go to the new one, and earlier files stay where they are.
     */
    public StorageView connect(R2Form form, boolean replace) {
        UUID workspaceId = workspace.id();
        Optional<StorageConnection> before = connections.find(workspaceId);
        if (before.isPresent() && !replace) {
            throw new Conflict("storage.exists", "This workspace keeps files in " + before.get().place()
                    + " already. Switch to the new storage to use it for new uploads.");
        }
        StorageConnection connection = candidate(form);
        test(connection, form.secret());
        if (!connections.save(connection, form.secret().strip(), replace)) {
            throw new Conflict("storage.exists", "This workspace has storage connected already. Switch to the new storage to use it for new uploads.");
        }
        log.info("Workspace {} keeps files in R2 now: connection {}, bucket {}, replaced {}", workspaceId,
                connection.id(), connection.bucket(), before.map(StorageConnection::id).orElse(null));
        return StorageView.of(connection);
    }

    /** Checks the connected storage again with its saved key. */
    public StorageView test() {
        UUID workspaceId = workspace.id();
        StorageConnection connection = connections.find(workspaceId).orElseThrow(StorageGone::new);
        String secret = connections.secret(workspaceId, connection.id()).orElseThrow(StorageGone::new);
        test(connection, secret);
        StorageConnection checked = connection.checked(clock.instant());
        // Only this connection's check time: a switch made while the check ran stays as it is.
        if (!connections.markChecked(workspaceId, connection.id(), checked.checkedAt())) {
            throw new StorageGone();
        }
        return StorageView.of(checked);
    }

    /**
     * New uploads are kept in ConXist again; files in the bucket stay there. Not while agents use the storage (ADR 0037):
     * they first let go of it.
     */
    public void disconnect() {
        UUID workspaceId = workspace.id();
        List<String> users = agents.storageUses().stream().map(AgentBriefs.StorageUse::agentName).distinct().toList();
        if (!users.isEmpty()) {
            throw new Conflict("storage.in-use", "Agents use this storage: " + String.join(", ", users)
                    + ". Take it off those agents first.");
        }
        if (!connections.delete(workspaceId)) {
            throw new StorageGone();
        }
        log.info("Workspace {} disconnected its storage", workspaceId);
    }

    @Override
    public Optional<String> put(UUID workspaceId, String path, byte[] content) {
        if (!path.startsWith(workspaceId + "/")) {
            throw new IllegalArgumentException("A stored file's path starts with its workspace");
        }
        Optional<StorageConnection> found = connections.find(workspaceId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        StorageConnection connection = found.get();
        try {
            objects.put(bucket(connection), connection.objectKey(path), content);
        } catch (ObjectStore.Failure failure) {
            log.warn("Could not store a file of workspace {} in its storage {}: {}", workspaceId, connection.id(),
                    failure.reason());
            throw new InvalidStorage("put-failed", "ConXist couldn't save the file in your R2 bucket. Check Cloudflare R2"
                    + " in Settings › Connections, then try again.");
        }
        return Optional.of(WorkspaceStorage.reference(connection.id(), path));
    }

    @Override
    public Optional<List<StoredFile>> files(UUID workspaceId, String rawFolder, int max) {
        String folder = StoragePath.folder(rawFolder);
        if (StoragePath.reserved(folder)) {
            throw new InvalidStorage("reserved", "That place is kept for ConXist's memories and knowledge.");
        }
        StoragePlaces.Place place = places.of(workspaceId);
        String prefix = place.key(folder);
        List<StoredFile> files = new ArrayList<>();
        String cursor = null;
        do {
            ObjectStore.Listing listing = listing(place, prefix, cursor);
            for (ObjectStore.Entry entry : listing.files()) {
                String name = entry.key().startsWith(prefix) ? entry.key().substring(prefix.length()) : "";
                if (name.isEmpty() || name.contains("/") || name.startsWith(StoragePath.CHECK_FILE_PREFIX)) {
                    continue;
                }
                files.add(new StoredFile(folder + name, place.reference(folder + name), entry.size()));
                if (files.size() > max) {
                    return Optional.of(List.copyOf(files));
                }
            }
            cursor = listing.next();
        } while (cursor != null);
        return Optional.of(List.copyOf(files));
    }

    @Override
    public Optional<StoredFile> file(UUID workspaceId, String rawPath) {
        String path = StoragePath.file(rawPath);
        if (StoragePath.reserved(path)) {
            throw new InvalidStorage("reserved", "That place is kept for ConXist's memories and knowledge.");
        }
        StoragePlaces.Place place = places.of(workspaceId);
        String key = place.key(path);
        return listing(place, key, null).files().stream()
                .filter(entry -> entry.key().equals(key)).findFirst()
                .map(entry -> new StoredFile(path, place.reference(path), entry.size()));
    }

    /** A file in the workspace's bucket, by its reference, or one in ConXist's own storage (ADR 0039), by its path. */
    @Override
    public byte[] read(String reference) {
        if (!WorkspaceStorage.holds(reference)) {
            UUID workspaceId = ownWorkspace(reference).orElseThrow(() -> new InvalidStorage("no-file",
                    "That file isn't in this workspace's storage."));
            StoragePlaces.Place place = places.conxist(workspaceId);
            try {
                return place.store().get(place.bucket(), reference);
            } catch (ObjectStore.Failure failure) {
                log.info("Reading a file kept in ConXist failed: {}", failure.reason());
                throw new InvalidStorage(failure.reason() == ObjectStore.Failure.Reason.NO_FILE ? "no-file" : "read-failed",
                        failure.getMessage());
            }
        }
        Target target = target(reference).orElseThrow(() -> new InvalidStorage("r2-no-file",
                "That file is in storage this workspace no longer has connected."));
        try {
            return objects.get(target.bucket(), target.key());
        } catch (ObjectStore.Failure failure) {
            log.info("Reading a stored file failed: {}", failure.reason());
            throw new InvalidStorage("r2-" + failure.reason().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
                    failure.getMessage());
        }
    }

    /** The workspace a path in ConXist's own storage belongs to: its first part, when that is the current one. */
    private Optional<UUID> ownWorkspace(String path) {
        int slash = path == null ? -1 : path.indexOf('/');
        if (slash < 0) {
            return Optional.empty();
        }
        try {
            UUID workspaceId = UUID.fromString(path.substring(0, slash));
            return workspaceId.equals(workspace.id()) ? Optional.of(workspaceId) : Optional.empty();
        } catch (IllegalArgumentException notOurs) {
            return Optional.empty();
        }
    }

    private ObjectStore.Listing listing(StoragePlaces.Place place, String prefix, String cursor) {
        try {
            return place.store().list(place.bucket(), prefix, cursor, BrowseStorage.PAGE);
        } catch (ObjectStore.Failure failure) {
            log.info("Listing storage {} for workspace {} failed: {}", place.name(), place.workspaceId(), failure.reason());
            if (failure.reason() == ObjectStore.Failure.Reason.DENIED) {
                throw new InvalidStorage("r2-list-denied", "Cloudflare R2 didn't let ConXist list this folder. Give the API "
                        + "token Object Read & Write on the bucket, then Test connection in Settings › Connections.");
            }
            throw new InvalidStorage("r2-" + failure.reason().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
                    failure.getMessage());
        }
    }

    @Override
    public void delete(String reference) {
        Target target = target(reference).orElseThrow(() -> new IllegalStateException(
                "The file is in storage this workspace no longer has connected; it stays there"));
        objects.delete(target.bucket(), target.key());
    }

    @Override
    public Runnable removal(UUID workspaceId, List<String> references) {
        List<Target> targets = references.stream().filter(WorkspaceStorage::holds)
                .filter(reference -> WorkspaceStorage.path(reference).startsWith(workspaceId + "/"))
                .map(this::target).flatMap(Optional::stream).toList();
        return () -> {
            java.util.Map<String, Integer> failed = new java.util.TreeMap<>();
            for (Target target : targets) {
                try {
                    objects.delete(target.bucket(), target.key());
                } catch (ObjectStore.Failure failure) {
                    failed.merge(failure.reason().name(), 1, Integer::sum);
                } catch (RuntimeException failure) {
                    failed.merge(failure.getClass().getSimpleName(), 1, Integer::sum);
                }
            }
            if (!failed.isEmpty()) {
                log.warn("Could not remove some of the {} files of deleted workspace {} from its storage: {}",
                        targets.size(), workspaceId, failed);
            }
        };
    }

    private record Target(ObjectStore.Bucket bucket, String key) {
    }

    /** Where a reference's file is, when it names this workspace's current connection. */
    private Optional<Target> target(String reference) {
        if (!WorkspaceStorage.holds(reference)) {
            return Optional.empty();
        }
        String rest = reference.substring(REFERENCE_PREFIX.length());
        int at = rest.indexOf(':');
        String path = WorkspaceStorage.path(reference);
        int slash = path.indexOf('/');
        if (at < 0 || slash < 0) {
            return Optional.empty();
        }
        UUID connectionId;
        UUID workspaceId;
        try {
            connectionId = UUID.fromString(rest.substring(0, at));
            workspaceId = UUID.fromString(path.substring(0, slash));
        } catch (IllegalArgumentException notOurs) {
            return Optional.empty();
        }
        return connections.find(workspaceId).filter(connection -> connection.id().equals(connectionId))
                .flatMap(connection -> connections.secret(workspaceId, connection.id())
                        .map(secret -> new Target(bucket(connection, secret), connection.objectKey(path))));
    }

    private ObjectStore.Bucket bucket(StorageConnection connection) {
        String secret = connections.secret(connection.workspaceId(), connection.id()).orElseThrow(StorageGone::new);
        return bucket(connection, secret);
    }

    static ObjectStore.Bucket bucket(StorageConnection connection, String secret) {
        return new ObjectStore.Bucket(connection.accountId(), connection.bucket(), connection.accessKeyId(), secret);
    }

    private StorageConnection candidate(R2Form form) {
        return StorageConnection.r2(UUID.randomUUID(), workspace.id(), form.accountId(), form.bucket(), form.folder(),
                form.accessKeyId(), form.secret(), clock.instant());
    }

    /** Writes, reads and removes one file in the folder; says in plain words what went wrong. */
    private void test(StorageConnection connection, String secret) {
        ObjectStore.Bucket bucket = bucket(connection, secret.strip());
        String key = connection.objectKey(".conxist-check-" + UUID.randomUUID());
        try {
            objects.put(bucket, key, CHECK);
            if (!Arrays.equals(objects.get(bucket, key), CHECK)) {
                throw new InvalidStorage("read", "R2 gave back a different file than ConXist wrote. Check the bucket.");
            }
            objects.delete(bucket, key);
        } catch (ObjectStore.Failure failure) {
            log.info("Storage check for workspace {} failed: {}", connection.workspaceId(), failure.reason());
            throw refusal(failure);
        }
    }

    /** The workspace has no storage connected (any more). */
    static final class StorageGone extends NotFound {

        StorageGone() {
            super("storage.not-found", "This workspace has no storage connected.");
        }
    }
}
