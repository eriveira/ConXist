package com.conxist.capture.application;

import java.util.UUID;
import com.conxist.capture.DocumentOrigin;
import com.conxist.capture.domain.CapturedDocument;
import com.conxist.capture.domain.DocumentTitle;
import com.conxist.capture.domain.UploadPolicy;
import com.conxist.platform.RuleViolation;
import com.conxist.sources.Provider;
import com.conxist.sources.SourceCatalog;

/** Takes an uploaded file into an upload source: keep the file, read its text, send it to the hub. */
public final class CaptureUpload {

    private final CaptureSources sources;
    private final UploadPolicy policy;
    private final TextExtractor extractor;
    private final FileStore files;
    private final CapturedDocumentRepository documents;
    private final ReadingFolderRepository folders;
    private final CaptureContext context;

    public CaptureUpload(SourceCatalog catalog, UploadPolicy policy, TextExtractor extractor, FileStore files,
            CapturedDocumentRepository documents, ReadingFolderRepository folders, CaptureContext context) {
        this.folders = folders;
        this.sources = new CaptureSources(catalog);
        this.policy = policy;
        this.extractor = extractor;
        this.files = files;
        this.documents = documents;
        this.context = context;
    }

    public DocumentSummary capture(UUID sourceId, String fileName, byte[] content) {
        sources.require(sourceId, Provider.UPLOAD);
        UUID workspaceId = context.workspace().id();
        String ownFolder = sourceId + "/";
        if (folders.bySource(workspaceId, sourceId).filter(folder -> !folder.folder().equals(ownFolder)).isPresent()) {
            // Its files are a folder of the workspace's storage (ADR 0038): they go there, from the storage view.
            throw new RuleViolation("upload.use-storage", "This source reads a folder of your storage. Upload to that folder "
                    + "from your storage.");
        }
        String mediaType = extractor.detectMediaType(content, fileName);
        policy.check(mediaType, content.length);
        String text = extractor.extractText(content, mediaType);
        String storageKey = files.store(workspaceId, sourceId, content);
        CapturedDocument document = new CapturedDocument(UUID.randomUUID(), workspaceId, sourceId,
                DocumentTitle.from(fileName), mediaType, content.length, text, DocumentOrigin.UPLOAD, storageKey,
                context.clock().instant());
        try {
            context.unitOfWork().inTransaction(() -> {
                // The source's own folder, named by its id, is one agents can read (ADR 0038).
                folders.saveIfNew(new ReadingFolderRepository.Folder(sourceId, workspaceId, ownFolder, true),
                        document.capturedAt());
                return context.saveAndAnnounce(documents, document);
            });
        } catch (RuntimeException failure) {
            // A file with no document pointing to it could never be found or deleted again.
            files.delete(storageKey);
            throw failure;
        }
        return DocumentSummary.of(document);
    }

}
