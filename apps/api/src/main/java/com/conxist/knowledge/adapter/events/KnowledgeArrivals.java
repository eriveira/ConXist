package com.conxist.knowledge.adapter.events;

import com.conxist.capture.DocumentDeleted;
import com.conxist.capture.DocumentEdited;
import com.conxist.knowledge.application.KnowledgeStore;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * A deleted meeting's passages go at once; an edited one is indexed again on the next pass, its passages answering
 * until then. New meetings need no event: each pass finds them. The JDBC event registry retries a listener that fails.
 */
@Component
class KnowledgeArrivals {

    private final KnowledgeStore store;

    KnowledgeArrivals(KnowledgeStore store) {
        this.store = store;
    }

    @ApplicationModuleListener
    void on(DocumentDeleted event) {
        store.deleteDocument(event.workspaceId(), event.documentId());
    }

    @ApplicationModuleListener
    void on(DocumentEdited event) {
        store.forget(event.workspaceId(), event.documentId());
    }
}
