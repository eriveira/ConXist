package com.conxist.capture.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.capture.domain.CapturedDocument;
import com.conxist.capture.domain.DocumentTitle;

public interface CapturedDocumentRepository {

    /** Saves the document unless its source already holds one with the same origin reference. */
    boolean saveIfNew(CapturedDocument document);

    /** True when the source holds this document, or a person deleted it and asked ConXist to keep it out. */
    boolean exists(UUID workspaceId, UUID sourceId, String originReference);

    /**
     * Removes the document. With {@code keepOut}, its origin reference is remembered so that it is never captured
     * into the same source again. Returns false when it was already gone.
     */
    boolean delete(CapturedDocument document, boolean keepOut, Instant deletedAt);

    /** What this workspace already has of these recordings, in any source; a reference not listed is new to it. */
    Map<String, Known> known(UUID workspaceId, Collection<String> originReferences);

    /** HELD: a source holds it now. DELETED: a person deleted it and ConXist keeps it out of that source. */
    enum Known { HELD, DELETED }

    /**
     * Stores a person's correction of {@code before}, keeping the text and title as imported on the first one. False,
     * with nothing changed, when the document is gone or was edited or restored since {@code before} was read.
     */
    boolean saveEdit(CapturedDocument before, DocumentTitle title, String text, Instant editedAt);

    /**
     * Puts back the text and title as imported and returns the document as it is now. Empty, with nothing changed, when
     * the document is gone, has no edits, or was edited or restored since {@code before} was read.
     */
    Optional<CapturedDocument> restore(CapturedDocument before);

    List<CapturedDocument> findBySource(UUID workspaceId, UUID sourceId);

    /** The uploads these stored files' references hold, by reference, without their text (ADR 0036). */
    Map<String, Stored> uploadsByReference(UUID workspaceId, Collection<String> references);

    /** An upload as the storage explorer names it. */
    record Stored(UUID id, UUID sourceId, String title) {
    }

    Optional<CapturedDocument> find(UUID workspaceId, UUID sourceId, UUID documentId);

    /** The document of the source that holds this origin reference, such as a stored file's. */
    Optional<CapturedDocument> findByReference(UUID workspaceId, UUID sourceId, String originReference);

    /** Keeps this reference out of the source from now on, as a delete with keep-out does (ADR 0038: a file turned off). */
    void keepOut(UUID workspaceId, UUID sourceId, String originReference, Instant at);

    /** Lets a reference kept out of the source in again. */
    void letIn(UUID workspaceId, UUID sourceId, String originReference);

    /** Lets every reference kept out of the source in again. */
    void letAllIn(UUID workspaceId, UUID sourceId);
}
