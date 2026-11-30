package com.conxist.connectors.adapter.storage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import com.conxist.connectors.application.ObjectStore;
import com.conxist.platform.SecretBox;

/**
 * ConXist's own storage (ADR 0039): the files of a workspace with no bucket connected, on ConXist's disk, each sealed
 * with the key it is kept under, as Capture's uploads always were ({@code LocalFileStore}), so those are found here
 * too. Keys are paths below the storage folder; one that would leave it, or names the folder itself, is refused. The
 * bucket a call names is not used: there is one place.
 */
public final class LocalObjectStore implements ObjectStore {

    /** Files being written wait here, outside every workspace's folder, so a listing never shows half a file. */
    private static final String WRITING = ".writing";

    private final Path root;
    private final SecretBox box;

    public LocalObjectStore(Path root, SecretBox box) {
        this.root = root.toAbsolutePath().normalize();
        this.box = box;
    }

    @Override
    public void put(Bucket bucket, String key, byte[] content) {
        Path target = file(key);
        try {
            Files.createDirectories(target.getParent());
            Path writing = root.resolve(WRITING);
            Files.createDirectories(writing);
            Path temporary = writing.resolve(UUID.randomUUID().toString());
            Files.write(temporary, box.seal(content, context(key)));
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException notOnThisDisk) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            throw new Failure(Failure.Reason.UNREACHABLE, "ConXist couldn't save the file. Try again.");
        }
    }

    @Override
    public byte[] get(Bucket bucket, String key) {
        Path target = file(key);
        try {
            return box.open(Files.readAllBytes(target), context(key));
        } catch (NoSuchFileException gone) {
            throw new Failure(Failure.Reason.NO_FILE, "That file isn't there any more.");
        } catch (IOException failure) {
            throw new Failure(Failure.Reason.UNREACHABLE, "ConXist couldn't read the file. Try again.");
        }
    }

    @Override
    public void delete(Bucket bucket, String key) {
        Path target = file(key);
        try {
            Files.deleteIfExists(target);
            // An empty folder goes with its last file, as it does in a bucket.
            Path folder = target.getParent();
            while (folder != null && !folder.equals(root) && folder.getParent() != null && !folder.getParent().equals(root)
                    && isEmpty(folder)) {
                Files.deleteIfExists(folder);
                folder = folder.getParent();
            }
        } catch (IOException failure) {
            throw new Failure(Failure.Reason.UNREACHABLE, "ConXist couldn't remove the file. Try again.");
        }
    }

    @Override
    public List<BucketInfo> buckets(Bucket key) {
        throw new UnsupportedOperationException("ConXist's own storage has no buckets");
    }

    @Override
    public void reach(Bucket bucket) {
        throw new UnsupportedOperationException("ConXist's own storage has no buckets");
    }

    @Override
    public boolean exists(Bucket bucket, String key) {
        return Files.isRegularFile(file(key));
    }

    /**
     * What sits right under {@code prefix}, by name; {@code cursor} is the last name of the page before. A prefix that
     * doesn't end in {@code /} lists the names in its folder that start with its last part.
     */
    @Override
    public Listing list(Bucket bucket, String prefix, String cursor, int max) {
        int slash = prefix.lastIndexOf('/');
        String folderKey = slash < 0 ? "" : prefix.substring(0, slash + 1);
        String start = prefix.substring(slash + 1);
        if (folderKey.isEmpty()) {
            throw new IllegalArgumentException("A listing starts inside a workspace's folder");
        }
        Path folder = within(folderKey.substring(0, folderKey.length() - 1));
        if (!Files.isDirectory(folder)) {
            return new Listing(List.of(), List.of(), null);
        }
        TreeMap<String, Path> names = new TreeMap<>();
        try (DirectoryStream<Path> children = Files.newDirectoryStream(folder)) {
            for (Path child : children) {
                String name = child.getFileName().toString();
                if (name.startsWith(start) && (cursor == null || name.compareTo(cursor) > 0)) {
                    names.put(name, child);
                }
            }
        } catch (IOException failure) {
            throw new Failure(Failure.Reason.UNREACHABLE, "ConXist couldn't list the folder. Try again.");
        }
        List<String> folders = new ArrayList<>();
        List<Entry> files = new ArrayList<>();
        String last = null;
        for (var each : names.entrySet()) {
            if (folders.size() + files.size() == max) {
                return new Listing(folders, files, last);
            }
            Path child = each.getValue();
            try {
                if (Files.isDirectory(child)) {
                    folders.add(folderKey + each.getKey() + "/");
                } else if (Files.isRegularFile(child)) {
                    files.add(new Entry(folderKey + each.getKey(), Math.max(0, Files.size(child) - SecretBox.OVERHEAD),
                            Files.getLastModifiedTime(child).toInstant()));
                }
            } catch (IOException gone) {
                continue;
            }
            last = each.getKey();
        }
        return new Listing(folders, files, null);
    }

    private static boolean isEmpty(Path folder) throws IOException {
        try (DirectoryStream<Path> children = Files.newDirectoryStream(folder)) {
            return !children.iterator().hasNext();
        }
    }

    /** The sealed value is bound to its key, so a file cannot be moved under another one. */
    private static byte[] context(String key) {
        return key.getBytes(StandardCharsets.UTF_8);
    }

    private Path file(String key) {
        if (key.isEmpty() || key.endsWith("/")) {
            throw new IllegalArgumentException("A file's key names a file");
        }
        return within(key);
    }

    /** A path below the storage folder and inside a workspace's folder; never the folder ConXist writes through. */
    private Path within(String key) {
        if (key.startsWith("/") || key.contains("\\") || key.contains("\0")) {
            throw new IllegalArgumentException("A stored file's key must stay inside the storage folder");
        }
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root) || target.equals(root) || target.startsWith(root.resolve(WRITING))) {
            throw new IllegalArgumentException("A stored file's key must stay inside the storage folder");
        }
        return target;
    }
}
