package com.conxist.capture.application;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.conxist.capture.DocumentOrigin;
import com.conxist.capture.domain.CapturedDocument;
import com.conxist.capture.domain.DocumentTitle;
import com.conxist.capture.domain.RejectedDocument;
import com.conxist.capture.domain.UploadPolicy;
import com.conxist.connectors.WorkspaceStorage;
import com.conxist.connectors.WorkspaceStorage.StoredFile;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import com.conxist.sources.NewSources;
import com.conxist.sources.Provider;
import com.conxist.sources.SourceCatalog;
import com.conxist.sources.SourceSummary;

/**
 * "Agents can read" (ADR 0038): a person turns it on for a folder of the workspace's storage, and ConXist reads the text
 * of the files right in it into an upload source, so agents can use it; turning it off forgets that text and keeps the
 * files. A file in a folder that is on can be turned off on its own (it is kept out until turned on again), or on, which
 * reads it now, such as a file just uploaded there.
 */
public final class ReadFolders {

    private static final System.Logger log = System.getLogger(ReadFolders.class.getName());
    /** The most files a folder may have when it is turned on: they are read in one go. */
    public static final int MAX_FILES = 100;
    private static final int MAX_NAME = 80;

    private final ReadingFolderRepository folders;
    private final CapturedDocumentRepository documents;
    private final WorkspaceStorage storage;
    private final SourceCatalog catalog;
    private final NewSources newSources;
    private final UploadPolicy policy;
    private final TextExtractor extractor;
    private final CaptureContext context;

    public ReadFolders(ReadingFolderRepository folders, CapturedDocumentRepository documents, WorkspaceStorage storage,
            SourceCatalog catalog, NewSources newSources, UploadPolicy policy, TextExtractor extractor,
            CaptureContext context) {
        this.folders = folders;
        this.documents = documents;
        this.storage = storage;
        this.catalog = catalog;
        this.newSources = newSources;
        this.policy = policy;
        this.extractor = extractor;
        this.context = context;
    }

    /** What turning a folder on did: how many files ConXist read, and how many it couldn't (kind, size, or unreadable). */
    public record FolderReading(String folder, boolean reading, int read, int unreadable) {
    }

    /** A file after a person turned it on or off: on means ConXist holds its text. */
    public record FileReading(String path, boolean reading, UUID documentId) {
    }

    /**
     * A folder agents can read: its path, relative to the workspace's own folder and ending in {@code /}, and the name
     * people know it by, its source's (an old upload source's folder is named by the source's id).
     */
    public record ReadingFolder(String folder, String name) {
    }

    /** The folders agents can read, by path, for example to pick one as what a flow reads (ADR 0045, ADR 0046). */
    public List<ReadingFolder> reading() {
        java.util.Map<UUID, String> names = new java.util.HashMap<>();
        catalog.list().forEach(source -> names.put(source.id(), source.name()));
        return folders.reading(context.workspace().id()).stream()
                .map(folder -> new ReadingFolder(folder.folder(), names.getOrDefault(folder.sourceId(), folder.folder())))
                .toList();
    }

    public FolderReading turnOn(String rawFolder) {
        String folder = folderOf(rawFolder);
        UUID workspaceId = context.workspace().id();
        List<StoredFile> files = storage.files(workspaceId, folder, MAX_FILES).orElseThrow(ReadFolders::noStorage);
        if (files.size() > MAX_FILES) {
            throw new RuleViolation("reading.too-many-files", "This folder has more than " + MAX_FILES + " files. Put them in "
                    + "smaller folders, then turn this on for each.");
        }
        ReadingFolderRepository.Folder found = folders.byFolder(workspaceId, folder).orElse(null);
        UUID sourceId = found != null ? found.sourceId() : newSources.add(Provider.UPLOAD, freeName(folder)).id();
        if (found == null || !found.reading()) {
            folders.save(new ReadingFolderRepository.Folder(sourceId, workspaceId, folder, true), context.clock().instant());
        }
        int read = 0;
        int unreadable = 0;
        for (StoredFile file : files) {
            if (documents.exists(workspaceId, sourceId, file.reference())) {
                continue;
            }
            if (read(workspaceId, sourceId, file).isPresent()) {
                read++;
            } else {
                unreadable++;
            }
        }
        log.log(System.Logger.Level.INFO, "Workspace {0} turned on reading for a folder of source {1}: {2} read, {3} not",
                workspaceId, sourceId, read, unreadable);
        return new FolderReading(folder, true, read, unreadable);
    }

    public FolderReading turnOff(String rawFolder) {
        String folder = folderOf(rawFolder);
        UUID workspaceId = context.workspace().id();
        ReadingFolderRepository.Folder found = folders.byFolder(workspaceId, folder).orElse(null);
        if (found == null || !found.reading()) {
            return new FolderReading(folder, false, 0, 0);
        }
        context.unitOfWork().inTransaction(() -> {
            for (CapturedDocument document : documents.findBySource(workspaceId, found.sourceId())) {
                // The file stays in the storage: only the text ConXist read is forgotten.
                context.deleteAndAnnounce(documents, document, false);
            }
            documents.letAllIn(workspaceId, found.sourceId());
            folders.save(new ReadingFolderRepository.Folder(found.sourceId(), workspaceId, folder, false),
                    context.clock().instant());
            return null;
        });
        log.log(System.Logger.Level.INFO, "Workspace {0} turned off reading for the folder of source {1}", workspaceId,
                found.sourceId());
        return new FolderReading(folder, false, 0, 0);
    }

    public FileReading file(String rawPath, boolean on) {
        UUID workspaceId = context.workspace().id();
        StoredFile file = storage.file(workspaceId, rawPath).orElseThrow(() -> storage.files(workspaceId, "", 0).isEmpty()
                ? noStorage() : new NotFound("storage.file-not-found", "That file isn't in the bucket any more."));
        String folder = file.path().substring(0, file.path().lastIndexOf('/') + 1);
        ReadingFolderRepository.Folder found = folder.isEmpty() ? null
                : folders.byFolder(workspaceId, folder).filter(ReadingFolderRepository.Folder::reading).orElse(null);
        if (found == null) {
            throw new RuleViolation("reading.folder-off", "Turn on Agents can read for its folder first.");
        }
        Optional<CapturedDocument> held = documents.findByReference(workspaceId, found.sourceId(), file.reference());
        if (on) {
            if (held.isPresent()) {
                return new FileReading(file.path(), true, held.get().id());
            }
            documents.letIn(workspaceId, found.sourceId(), file.reference());
            CapturedDocument document = read(workspaceId, found.sourceId(), file)
                    .orElseThrow(() -> new RejectedDocument("unreadable", "ConXist can't read this file. It stays in the "
                            + "bucket as it is."));
            return new FileReading(file.path(), true, document.id());
        }
        context.unitOfWork().inTransaction(() -> {
            held.ifPresent(document -> context.deleteAndAnnounce(documents, document, true));
            documents.keepOut(workspaceId, found.sourceId(), file.reference(), context.clock().instant());
            return null;
        });
        return new FileReading(file.path(), false, null);
    }

    /** Reads one file into the source; empty when ConXist can't: its kind, its size, or no text it can read. */
    private Optional<CapturedDocument> read(UUID workspaceId, UUID sourceId, StoredFile file) {
        String name = file.path().substring(file.path().lastIndexOf('/') + 1);
        try {
            if (file.size() > policy.maxBytes() || file.size() == 0) {
                return Optional.empty();
            }
            byte[] content = storage.read(file.reference());
            String mediaType = extractor.detectMediaType(content, name);
            policy.check(mediaType, content.length);
            String text = extractor.extractText(content, mediaType);
            CapturedDocument document = new CapturedDocument(UUID.randomUUID(), workspaceId, sourceId,
                    DocumentTitle.from(name), mediaType, content.length, text, DocumentOrigin.UPLOAD, file.reference(),
                    context.clock().instant());
            if (context.saveAndAnnounce(documents, document)) {
                return Optional.of(document);
            }
            return documents.findByReference(workspaceId, sourceId, file.reference());
        } catch (RejectedDocument cannotRead) {
            return Optional.empty();
        }
    }

    /** The source's name: the folder's own name, made unique among the workspace's sources. */
    private String freeName(String folder) {
        String base = folder.substring(0, folder.length() - 1);
        base = base.substring(base.lastIndexOf('/') + 1).strip();
        if (base.isEmpty()) {
            base = "Files";
        }
        if (base.length() > MAX_NAME - 5) {
            base = base.substring(0, MAX_NAME - 5).strip();
        }
        Set<String> taken = new java.util.HashSet<>();
        for (SourceSummary source : catalog.list()) {
            taken.add(source.name().toLowerCase(java.util.Locale.ROOT));
        }
        String name = base;
        for (int copy = 2; taken.contains(name.toLowerCase(java.util.Locale.ROOT)); copy++) {
            name = base + " (" + copy + ")";
        }
        return name;
    }

    /** A folder below the workspace's own one; the storage checks it stays inside. */
    private static String folderOf(String raw) {
        String folder = raw == null ? "" : raw.strip();
        if (folder.isEmpty() || folder.equals("/")) {
            throw new RuleViolation("reading.top", "Pick a folder: agents read folders, not the top of your storage.");
        }
        return folder.endsWith("/") ? folder : folder + "/";
    }

    private static NotFound noStorage() {
        return new NotFound("storage.not-found", "This workspace has no storage connected.");
    }
}
