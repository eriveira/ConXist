package com.conxist.knowledge.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.conxist.knowledge.domain.KnowledgeSettings;
import com.conxist.knowledge.domain.Passages;

/** Where the knowledge module keeps a workspace's settings, which meetings it indexed and their passages. */
public interface KnowledgeStore {

    Optional<Saved> settings(UUID workspaceId);

    /** False when the settings changed since {@code revision}. */
    boolean saveSettings(UUID workspaceId, KnowledgeSettings settings, long revision, Instant at);

    Set<UUID> sourcesOff(UUID workspaceId);

    void setSearched(UUID workspaceId, UUID sourceId, boolean searched);

    /** Every meeting of the workspace indexed or tried, by its id. */
    Map<UUID, Indexed> indexed(UUID workspaceId);

    /** How many passages each source has. */
    Map<UUID, Integer> passagesBySource(UUID workspaceId);

    /** How many passages each embedding model made. */
    Map<String, Integer> passagesByModel(UUID workspaceId);

    /** The meeting's passages become these, made with {@code recipe}, in one transaction. */
    void replace(UUID workspaceId, UUID sourceId, UUID documentId, String recipe, String model, List<Vectored> passages,
            Instant at);

    /** Indexing the meeting with {@code recipe} failed; its earlier passages, if any, stay. */
    void failed(UUID workspaceId, UUID sourceId, UUID documentId, String recipe, String problem, Instant at);

    /** The meeting is indexed again on the next pass; its passages answer until then. */
    void forget(UUID workspaceId, UUID documentId);

    /** Every meeting is indexed again; the passages answer until each is. */
    void forgetAll(UUID workspaceId);

    void deleteDocument(UUID workspaceId, UUID documentId);

    void deleteSource(UUID workspaceId, UUID sourceId);

    /** The passages made with {@code model} nearest to the vector, nearest first, at least {@code lowest} close. */
    List<Hit> nearest(UUID workspaceId, String model, float[] vector, int limit, double lowest);

    record Saved(KnowledgeSettings settings, long revision) {
    }

    /** @param problem why the last try failed, safe to show; null when it did not */
    record Indexed(UUID documentId, UUID sourceId, String recipe, int failures, String problem, Instant at) {
    }

    record Vectored(Passages.Passage passage, float[] vector) {
    }

    record Hit(UUID sourceId, UUID documentId, String from, String to, String text, double score) {
    }
}
