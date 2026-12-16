package com.conxist.knowledge.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.capture.MeetingLibrary;
import com.conxist.knowledge.Embedder;
import com.conxist.knowledge.KnowledgeSearch;
import com.conxist.knowledge.domain.KnowledgeSettings;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.platform.RuleViolation;

/**
 * Finds the passages closest to a question in the current workspace (ADR 0070). The question is embedded with the
 * model most of the passages were made with, so a search keeps answering from the index it has while a new model's
 * index is being made. A passage whose meeting is gone is left out. The question is never logged.
 */
public final class SearchKnowledge implements KnowledgeSearch {

    private static final System.Logger log = System.getLogger(SearchKnowledge.class.getName());
    /** The most characters a question may hold. */
    public static final int MAX_QUESTION = 1_000;

    private final KnowledgeStore store;
    private final MeetingLibrary library;
    private final Embedder embedder;
    private final WorkspaceKnowledge settings;
    private final CurrentWorkspace workspace;

    public SearchKnowledge(KnowledgeStore store, MeetingLibrary library, Embedder embedder,
            WorkspaceKnowledge settings, CurrentWorkspace workspace) {
        this.store = store;
        this.library = library;
        this.embedder = embedder;
        this.settings = settings;
        this.workspace = workspace;
    }

    @Override
    public Found search(String question, int limit) {
        String asked = question == null ? "" : question.strip();
        if (asked.isEmpty()) {
            throw new RuleViolation("knowledge.question-empty", "Write what to look for.");
        }
        if (asked.codePointCount(0, asked.length()) > MAX_QUESTION) {
            throw new RuleViolation("knowledge.question-too-long",
                    "A question can be up to " + MAX_QUESTION + " characters.");
        }
        if (!embedder.ready()) {
            return new Found(false, List.of());
        }
        UUID workspaceId = workspace.id();
        KnowledgeSettings current = settings.saved().settings();
        String model = store.passagesByModel(workspaceId).entrySet().stream()
                .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        if (model == null) {
            return new Found(true, List.of());
        }
        int wanted = limit > 0 ? Math.min(limit, MAX_RESULTS) : current.results();
        float[] vector;
        try {
            vector = embedder.embed(model, List.of(asked)).getFirst();
        } catch (Embedder.Failure failure) {
            throw new RuleViolation("knowledge.model-failed", failure.getMessage());
        }
        List<KnowledgeStore.Hit> hits = store.nearest(workspaceId, model, vector, wanted, current.lowestMatch());
        Map<UUID, Map<UUID, MeetingLibrary.Entry>> meetings = new HashMap<>();
        List<Passage> passages = new ArrayList<>();
        for (KnowledgeStore.Hit hit : hits) {
            MeetingLibrary.Entry meeting = meetings.computeIfAbsent(hit.sourceId(), this::meetingsOf)
                    .get(hit.documentId());
            if (meeting != null) {
                passages.add(new Passage(hit.sourceId(), hit.documentId(), meeting.title(), meeting.recordedAt(),
                        hit.from(), hit.to(), hit.text(), hit.score()));
            }
        }
        log.log(System.Logger.Level.INFO, "Workspace {0} searched its knowledge with {1}: {2} passages", workspaceId,
                model, passages.size());
        return new Found(true, passages);
    }

    private Map<UUID, MeetingLibrary.Entry> meetingsOf(UUID sourceId) {
        Map<UUID, MeetingLibrary.Entry> byId = new HashMap<>();
        library.list(sourceId).forEach(entry -> byId.put(entry.id(), entry));
        return byId;
    }
}
