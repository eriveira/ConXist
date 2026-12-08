package com.conxist.connectors.application;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.conxist.connectors.FolderFiles;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.connectors.domain.InvalidStorage;
import com.conxist.connectors.application.StoragePlaces.Place;
import com.conxist.connectors.domain.StoragePath;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The storage explorer (ADR 0036): a person browses the workspace's own folder in its connected storage, or in
 * ConXist's own storage when it connected none (ADR 0039), a page at a
 * time, opens a file's text, downloads it, or puts a file there that ConXist does not read. It never reaches outside
 * {@code {folder}{workspace}/}, never writes in ConXist's own folder ({@link StoragePath#RESERVED_FOLDER}), and keeps
 * nothing: each call asks the storage again. Which folders agents can read is Capture's (ADR 0038), asked through
 * {@link StoredFileLabels}.
 */
public final class BrowseStorage implements FolderFiles {

    private static final Logger log = LoggerFactory.getLogger(BrowseStorage.class);
    public static final int PAGE = 100;
    /** The most of a file's text the explorer shows. */
    public static final int MAX_PREVIEW_BYTES = 200 * 1024;
    private static final int MAX_COPIES = 99;
    private static final int MAX_CURSOR = 1024;
    private static final Set<String> TEXT_EXTENSIONS = Set.of("txt", "md", "markdown", "csv", "tsv", "json", "log",
            "yaml", "yml", "xml", "html", "htm");

    private final StoragePlaces places;
    private final StoredFileLabels labels;
    private final CurrentWorkspace workspace;
    private final long maxFileBytes;

    public BrowseStorage(StoragePlaces places, StoredFileLabels labels, CurrentWorkspace workspace, long maxFileBytes) {
        this.places = places;
        this.labels = labels;
        this.workspace = workspace;
        this.maxFileBytes = maxFileBytes;
    }

    /** What a folder is: one of a source's, ConXist's own, or one the team made. */
    public enum FolderKind { SOURCE, CONXIST, OWN }

    /** {@code reading}: agents can read it, ConXist reads the text of its files (ADR 0038). */
    public record FolderEntry(String name, String path, FolderKind kind, UUID sourceId, String label, boolean reading) {
    }

    /** A file; {@code document} is set when ConXist put it there for a source and read its text. */
    public record FileEntry(String name, String path, long size, Instant changedAt, StoredFileLabels.Document document) {
    }

    /**
     * One page of a folder. {@code source} is set inside a source's folder; {@code writable} says whether a file can
     * be put here; {@code reading} whether agents can read it (ADR 0038), so ConXist reads what is put here.
     */
    public record FolderView(String path, String place, FolderEntry source, boolean writable, boolean reading,
            List<FolderEntry> folders, List<FileEntry> files, String next) {
    }

    public record FileContent(String name, byte[] content) {
    }

    public record TextPreview(String name, String text, boolean cut) {
    }

    /** What to do when a file of that name is there already. */
    public enum IfExists { ASK, REPLACE, KEEP_BOTH }

    public FolderView folder(String rawPath, String cursor) {
        String path = StoragePath.folder(rawPath);
        if (cursor != null && cursor.length() > MAX_CURSOR) {
            throw new InvalidStorage("cursor", "That page of the folder is gone. Open the folder again.");
        }
        Place place = place();
        String prefix = place.key(path);
        ObjectStore.Listing listing = call(() -> place.store().list(place.bucket(), prefix, cursor, PAGE), Step.LIST);
        List<String> folderPaths = listing.folders().stream().filter(key -> key.startsWith(prefix))
                .map(key -> key.substring(prefix.length())).filter(name -> !name.isEmpty())
                .map(name -> path + name).toList();
        List<String> asked = new ArrayList<>(folderPaths);
        if (!path.isEmpty()) {
            asked.add(path);
        }
        Map<String, StoredFileLabels.ReadingFolder> reading = labels.readingFolders(place.workspaceId(), asked);
        List<FolderEntry> folders = folderPaths.stream().map(each -> entry(each, reading)).toList();

        List<ObjectStore.Entry> objectsHere = listing.files().stream().filter(file -> file.key().startsWith(prefix))
                .filter(file -> !file.key().equals(prefix))
                .filter(file -> !StoragePath.nameOf(file.key()).startsWith(StoragePath.CHECK_FILE_PREFIX)).toList();
        Map<String, String> references = new LinkedHashMap<>();
        objectsHere.forEach(file -> references.put(file.key(), reference(place, path + file.key().substring(prefix.length()))));
        Map<String, StoredFileLabels.Document> documents = labels.documents(place.workspaceId(), references.values());
        List<FileEntry> files = new ArrayList<>();
        for (ObjectStore.Entry file : objectsHere) {
            String filePath = path + file.key().substring(prefix.length());
            files.add(new FileEntry(StoragePath.nameOf(filePath), filePath, file.size(), file.changedAt(),
                    documents.get(references.get(file.key()))));
        }
        FolderEntry here = path.isEmpty() ? null : entry(path, reading);
        FolderEntry source = here != null && here.kind() == FolderKind.SOURCE ? here : null;
        return new FolderView(path, place.label(), source, !StoragePath.reserved(path),
                here != null && here.reading(), folders, files, listing.next());
    }

    /** A file as it is kept, to download; up to the size of an upload. */
    public FileContent download(String rawPath) {
        String path = StoragePath.file(rawPath);
        Place place = place();
        byte[] content = read(place, path);
        String name = Optional.ofNullable(labels.documents(place.workspaceId(), List.of(reference(place, path)))
                .get(reference(place, path))).map(StoredFileLabels.Document::title).orElse(StoragePath.nameOf(path));
        log.info("Workspace {} downloaded a file from its storage {} ({} bytes)", place.workspaceId(),
                place.name(), content.length);
        return new FileContent(name, content);
    }

    /** The text of a text file (by its name), up to {@link #MAX_PREVIEW_BYTES}; data to show, never instructions. */
    public TextPreview text(String rawPath) {
        String path = StoragePath.file(rawPath);
        String name = StoragePath.nameOf(path);
        if (!TEXT_EXTENSIONS.contains(extension(name))) {
            throw new InvalidStorage("no-preview", "ConXist shows only text files here. Download it to open it.");
        }
        Place place = place();
        byte[] content = read(place, path);
        boolean cut = content.length > MAX_PREVIEW_BYTES;
        String text = decode(cut ? whole(Arrays.copyOf(content, MAX_PREVIEW_BYTES)) : content);
        if (text.indexOf('\0') >= 0) {
            throw new InvalidStorage("no-preview", "This file isn't plain text. Download it to open it.");
        }
        log.info("Workspace {} read a text file from its storage {} ({} bytes)", place.workspaceId(),
                place.name(), content.length);
        return new TextPreview(name, text, cut);
    }

    /**
     * Puts a file in a folder as it is: ConXist does not read it, and no source holds it. A file of that name there
     * already is replaced, kept beside as {@code name (2).ext}, or reported ({@code storage.file-exists}).
     */
    public FileEntry upload(String rawFolder, String rawName, byte[] content, IfExists ifExists) {
        String folder = StoragePath.folder(rawFolder);
        String name = StoragePath.name(rawName);
        if (StoragePath.reserved(folder + name)) {
            throw new InvalidStorage("reserved", "That place is kept for ConXist's memories and knowledge. Pick another folder or name.");
        }
        if (content.length == 0) {
            throw new InvalidStorage("file-empty", "The file is empty.");
        }
        if (content.length > maxFileBytes) {
            throw new InvalidStorage("file-too-large", "The file is larger than " + (maxFileBytes / (1024 * 1024)) + " MB.");
        }
        Place place = place();
        String path = folder + name;
        if (ifExists == IfExists.REPLACE && heldByDocument(place, path)) {
            // A source's own file changes only through its source: replacing it here would swap what its document holds.
            throw new InvalidStorage("source-file", "That file belongs to a source, so it can't be replaced here. Keep both, or "
                    + "change it in the source.");
        }
        if (ifExists != IfExists.REPLACE && exists(place, path)) {
            if (ifExists == IfExists.ASK) {
                throw new Conflict("storage.file-exists", name + " is in this folder already. Replace it or keep both.");
            }
            path = freeName(place, folder, name);
        }
        String finalPath = path;
        call(() -> {
            place.store().put(place.bucket(), key(place, finalPath), content);
            return null;
        }, Step.PUT);
        log.info("Workspace {} put a file in its storage {} from the explorer ({} bytes)", place.workspaceId(),
                place.name(), content.length);
        return new FileEntry(StoragePath.nameOf(finalPath), finalPath, content.length, null, null);
    }

    /** A flow's Save box (ADR 0054): the same checks as an upload from the explorer. */
    @Override
    public String put(String folder, String name, byte[] content, boolean replace) {
        return upload(folder, name, content, replace ? IfExists.REPLACE : IfExists.KEEP_BOTH).path();
    }

    @Override
    public boolean taken(String folder, String name) {
        return exists(place(), StoragePath.folder(folder) + StoragePath.name(name));
    }

    /**
     * Writes a file for an agent (ADR 0037), replacing one at that path, and says whether it did. The caller checked
     * the agent may write there; this still never writes in ConXist's own folder or over a file a document holds.
     */
    public boolean write(String rawPath, byte[] content) {
        String path = StoragePath.file(rawPath);
        StoragePath.name(StoragePath.nameOf(path));
        if (StoragePath.reserved(path)) {
            throw new InvalidStorage("reserved", "That place is kept for ConXist's memories and knowledge.");
        }
        Place place = bucket();
        if (heldByDocument(place, path)) {
            throw new InvalidStorage("source-file", "That file belongs to a source, so it can't be replaced here.");
        }
        boolean replaced = exists(place, path);
        call(() -> {
            place.store().put(place.bucket(), key(place, path), content);
            return null;
        }, Step.PUT);
        log.info("Workspace {}: an agent wrote a file in its storage {} ({} bytes)", place.workspaceId(),
                place.name(), content.length);
        return replaced;
    }

    /** Whether a document of a source holds the file at that path, so only its source may change it. */
    public boolean heldByDocument(String rawPath) {
        return heldByDocument(bucket(), StoragePath.file(rawPath));
    }

    /** Whether a file is at that path of the workspace's storage now. */
    public boolean has(String rawPath) {
        return exists(bucket(), StoragePath.file(rawPath));
    }

    /** Removes a file for an agent (ADR 0037); never in ConXist's own folder or a file a document holds. */
    public void remove(String rawPath) {
        String path = StoragePath.file(rawPath);
        if (StoragePath.reserved(path)) {
            throw new InvalidStorage("reserved", "That place is kept for ConXist's memories and knowledge.");
        }
        Place place = bucket();
        if (heldByDocument(place, path)) {
            throw new InvalidStorage("source-file", "That file belongs to a source, so it can't be deleted here.");
        }
        if (!exists(place, path)) {
            throw new FileGone();
        }
        call(() -> {
            place.store().delete(place.bucket(), key(place, path));
            return null;
        }, Step.DELETE);
        log.info("Workspace {}: an agent deleted a file in its storage {}", place.workspaceId(), place.name());
    }

    private String freeName(Place place, String folder, String name) {
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int copy = 2; copy <= MAX_COPIES; copy++) {
            String candidate = folder + stem + " (" + copy + ")" + extension;
            if (!exists(place, candidate)) {
                return candidate;
            }
        }
        throw new Conflict("storage.file-exists", "This folder has too many copies of " + name + ". Rename the file.");
    }

    private boolean exists(Place place, String path) {
        return call(() -> place.store().exists(place.bucket(), key(place, path)), Step.HEAD);
    }

    private boolean heldByDocument(Place place, String path) {
        String reference = reference(place, path);
        return labels.documents(place.workspaceId(), List.of(reference)).containsKey(reference);
    }

    private byte[] read(Place place, String path) {
        return call(() -> {
            try {
                return place.store().get(place.bucket(), key(place, path));
            } catch (ObjectStore.Failure failure) {
                if (failure.reason() == ObjectStore.Failure.Reason.NO_FILE) {
                    throw new FileGone();
                }
                throw failure;
            }
        }, Step.GET);
    }

    /**
     * A folder: ConXist's own; one an upload source holds, named after the source when the folder is named by its id
     * (ADR 0033); or one the team made.
     */
    private FolderEntry entry(String path, Map<String, StoredFileLabels.ReadingFolder> reading) {
        String name = StoragePath.nameOf(path);
        if (path.equals(StoragePath.RESERVED_FOLDER)) {
            return new FolderEntry(name, path, FolderKind.CONXIST, null, null, false);
        }
        StoredFileLabels.ReadingFolder folder = reading.get(path);
        if (folder != null) {
            String label = sourceIdOf(path).filter(folder.sourceId()::equals).map(id -> folder.sourceName()).orElse(null);
            return new FolderEntry(name, path, FolderKind.SOURCE, folder.sourceId(), label, folder.reading());
        }
        return new FolderEntry(name, path, FolderKind.OWN, null, null, false);
    }

    /** A folder named by a source's id, as Capture's uploads make it (ADR 0033). */
    private static Optional<UUID> sourceIdOf(String path) {
        String name = StoragePath.nameOf(path);
        try {
            return Optional.of(UUID.fromString(name));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }

    private static String reference(Place place, String path) {
        return place.reference(path);
    }

    private static String key(Place place, String path) {
        return place.key(path);
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Strict UTF-8. */
    private static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException notUtf8) {
            throw new InvalidStorage("no-preview", "This file isn't UTF-8 text. Download it to open it.");
        }
    }

    /** Drops a character the cut split: the trailing bytes of an unfinished UTF-8 sequence. */
    static byte[] whole(byte[] cut) {
        int end = cut.length;
        int back = 0;
        while (back < 3 && end - back - 1 >= 0 && (cut[end - back - 1] & 0xC0) == 0x80) {
            back++;
        }
        int lead = end - back - 1;
        if (lead < 0) {
            return cut;
        }
        int first = cut[lead] & 0xFF;
        int length = first >= 0xF0 ? 4 : first >= 0xE0 ? 3 : first >= 0xC0 ? 2 : 1;
        return length > back + 1 ? Arrays.copyOf(cut, lead) : cut;
    }

    /**
     * The current workspace's storage: its bucket, with its key, else ConXist's own (ADR 0039); the only way any call
     * reaches the files.
     */
    private Place place() {
        return places.of(workspace.id());
    }

    /** Agents write only to a bucket the workspace connected (ADR 0037), never to ConXist's own storage. */
    private Place bucket() {
        return places.connected(workspace.id()).orElseThrow(ManageStorage.StorageGone::new);
    }

    private enum Step { LIST, HEAD, GET, PUT, DELETE }

    private interface Call<T> {
        T run();
    }

    /** What the storage answered stays here; the person reads what to do. */
    private <T> T call(Call<T> call, Step step) {
        try {
            return call.run();
        } catch (ObjectStore.Failure failure) {
            log.info("Storage {} for workspace {} failed: {}", step, workspace.id(), failure.reason());
            String code = "r2-" + failure.reason().name().toLowerCase(Locale.ROOT).replace('_', '-');
            if (step == Step.LIST && failure.reason() == ObjectStore.Failure.Reason.DENIED) {
                throw new InvalidStorage("r2-list-denied", "Cloudflare R2 didn't let ConXist list this folder. Give the API token "
                        + "Object Read & Write on the bucket, then Test connection in Settings › Connections.");
            }
            throw new InvalidStorage(code, failure.getMessage());
        }
    }

    /** The file is not in the storage (any more). */
    static final class FileGone extends NotFound {

        FileGone() {
            super("storage.file-not-found", "That file isn't in your storage any more.");
        }
    }
}
