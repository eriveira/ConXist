package com.conxist.knowledge.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import com.conxist.knowledge.Embedder;
import com.conxist.knowledge.domain.KnowledgeSettings;
import com.conxist.platform.Conflict;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.NotFound;
import com.conxist.sources.SourceCatalog;

/**
 * Settings, Knowledge (ADR 0070): the workspace's embedding model, how meetings are cut, how many passages a search
 * gives back, which sources it searches, and Re-index. A change to what the index is made with indexes again in the
 * background; the passages already made answer until each meeting is done.
 */
public final class WorkspaceKnowledge {

    private static final System.Logger log = System.getLogger(WorkspaceKnowledge.class.getName());

    private final KnowledgeStore store;
    private final SourceCatalog sources;
    private final CurrentWorkspace workspace;
    private final Clock clock;

    public WorkspaceKnowledge(KnowledgeStore store, SourceCatalog sources, CurrentWorkspace workspace, Clock clock) {
        this.store = store;
        this.sources = sources;
        this.workspace = workspace;
        this.clock = clock;
    }

    /** The settings with the revision a change must name; revision 0 when the workspace never saved any. */
    public KnowledgeStore.Saved saved() {
        return store.settings(workspace.id())
                .orElse(new KnowledgeStore.Saved(KnowledgeSettings.defaults(Embedder.MODELS), 0));
    }

    public KnowledgeStore.Saved change(KnowledgeSettings changed, long revision) {
        KnowledgeSettings checked = changed.checked(Embedder.MODELS);
        Instant now = clock.instant();
        if (saved().revision() != revision || !store.saveSettings(workspace.id(), checked, revision, now)) {
            throw new Conflict("knowledge.changed", "Knowledge settings changed in another tab or window. Reload to see "
                    + "them, then save again.");
        }
        log.log(System.Logger.Level.INFO, "Workspace {0} changed Knowledge: {1}, {2} results, lowest match {3}",
                workspace.id(), checked.recipe(), checked.results(), checked.lowestMatch());
        return new KnowledgeStore.Saved(checked, revision + 1);
    }

    /** Off, the source's passages are deleted; on again, the next pass indexes it. */
    public void search(UUID sourceId, boolean searched) {
        if (sources.find(sourceId).isEmpty()) {
            throw new NotFound("source.not-found", "There is no such source in this workspace.");
        }
        store.setSearched(workspace.id(), sourceId, searched);
        if (!searched) {
            store.deleteSource(workspace.id(), sourceId);
        }
        log.log(System.Logger.Level.INFO, "Workspace {0} {1} source {2}", workspace.id(),
                searched ? "searches" : "no longer searches", sourceId);
    }

    /** Every meeting is indexed again; what is indexed now answers until each one is done. */
    public void reindex() {
        store.forgetAll(workspace.id());
        log.log(System.Logger.Level.INFO, "Workspace {0} asked to index its meetings again", workspace.id());
    }
}
