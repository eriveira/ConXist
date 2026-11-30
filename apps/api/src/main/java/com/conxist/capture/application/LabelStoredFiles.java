package com.conxist.capture.application;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.sources.SourceCatalog;
import com.conxist.sources.SourceSummary;

/**
 * Names what Capture keeps in a workspace's storage, for the storage explorer (ADR 0036): a source's folder by the
 * source's name, an uploaded file by its document, and the folders agents can read (ADR 0038). Only the current
 * workspace's sources and documents are named.
 */
public final class LabelStoredFiles implements StoredFileLabels {

    private final SourceCatalog catalog;
    private final CapturedDocumentRepository documents;
    private final ReadingFolderRepository folders;

    public LabelStoredFiles(SourceCatalog catalog, CapturedDocumentRepository documents, ReadingFolderRepository folders) {
        this.catalog = catalog;
        this.documents = documents;
        this.folders = folders;
    }

    @Override
    public Map<String, ReadingFolder> readingFolders(UUID workspaceId, Collection<String> paths) {
        if (paths.isEmpty()) {
            return Map.of();
        }
        List<ReadingFolderRepository.Folder> found = folders.byFolders(workspaceId, paths);
        if (found.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> names = new LinkedHashMap<>();
        catalog.list().forEach(source -> names.put(source.id(), source.name()));
        Map<String, ReadingFolder> reading = new LinkedHashMap<>();
        found.stream().filter(folder -> names.containsKey(folder.sourceId()))
                .forEach(folder -> reading.put(folder.folder(), new ReadingFolder(folder.folder(), folder.sourceId(),
                        names.get(folder.sourceId()), folder.reading())));
        return reading;
    }

    @Override
    public Map<UUID, String> sourceNames(UUID workspaceId, Collection<UUID> sourceIds) {
        if (sourceIds.isEmpty()) {
            return Map.of();
        }
        Set<UUID> wanted = new HashSet<>(sourceIds);
        Map<UUID, String> names = new LinkedHashMap<>();
        catalog.list().stream().filter(source -> wanted.contains(source.id()))
                .forEach(source -> names.put(source.id(), source.name()));
        return names;
    }

    @Override
    public Map<String, Document> documents(UUID workspaceId, Collection<String> references) {
        Map<String, CapturedDocumentRepository.Stored> stored = documents.uploadsByReference(workspaceId, references);
        if (stored.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> sources = new LinkedHashMap<>();
        catalog.list().forEach(source -> sources.put(source.id(), source.name()));
        Map<String, Document> named = new LinkedHashMap<>();
        stored.forEach((reference, upload) -> {
            String sourceName = sources.get(upload.sourceId());
            if (sourceName != null) {
                named.put(reference, new Document(upload.sourceId(), sourceName, upload.id(), upload.title()));
            }
        });
        return named;
    }
}
