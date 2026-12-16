package com.conxist.knowledge.adapter.web;

import java.util.List;
import java.util.UUID;
import com.conxist.knowledge.Embedder;
import com.conxist.knowledge.KnowledgeSearch;
import com.conxist.knowledge.application.IndexMeetings;
import com.conxist.knowledge.application.KnowledgeStore;
import com.conxist.knowledge.application.SearchKnowledge;
import com.conxist.knowledge.application.WorkspaceKnowledge;
import com.conxist.knowledge.domain.KnowledgeSettings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Knowledge (ADR 0070): Settings › Knowledge (the embedding model, passages, sources searched, Re-index), where the
 * index stands for the Knowledge page's pop-up, and a person's search, which gives back passages only. Answers to a
 * question are written by the runs module ({@code POST /api/knowledge/ask}).
 */
@RestController
@RequestMapping("/api/knowledge")
class KnowledgeController {

    private final WorkspaceKnowledge knowledge;
    private final IndexMeetings index;
    private final KnowledgeSearch search;

    KnowledgeController(WorkspaceKnowledge knowledge, IndexMeetings index, KnowledgeSearch search) {
        this.knowledge = knowledge;
        this.index = index;
        this.search = search;
    }

    @GetMapping("/settings")
    SettingsView settings() {
        return view(knowledge.saved());
    }

    /** Saves everything at once, if nothing changed since {@code revision} was read (409 otherwise). */
    @PutMapping("/settings")
    SettingsView change(@Valid @RequestBody SettingsRequest request) {
        return view(knowledge.change(new KnowledgeSettings(request.model(), request.passageTokens(),
                request.overlapTurns(), request.results(), request.lowestMatch(), request.titleInFront()),
                request.revision()));
    }

    @GetMapping("/status")
    IndexMeetings.Status status() {
        return index.status();
    }

    @PutMapping("/sources/{sourceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void search(@PathVariable UUID sourceId, @Valid @RequestBody Searched request) {
        knowledge.search(sourceId, request.searched());
    }

    @PostMapping("/reindex")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void reindex() {
        knowledge.reindex();
    }

    /** A POST, so the question never sits in an address, an access log or the browser's history. */
    @PostMapping("/search")
    KnowledgeSearch.Found search(@Valid @RequestBody Question request) {
        return search.search(request.question(), 0);
    }

    private static SettingsView view(KnowledgeStore.Saved saved) {
        KnowledgeSettings settings = saved.settings();
        return new SettingsView(settings.model(), settings.passageTokens(), settings.overlapTurns(),
                settings.results(), settings.lowestMatch(), settings.titleInFront(), saved.revision(),
                Embedder.MODELS, new Limits(KnowledgeSettings.MIN_PASSAGE_TOKENS, KnowledgeSettings.MAX_PASSAGE_TOKENS,
                        KnowledgeSettings.MAX_OVERLAP_TURNS, KnowledgeSettings.MIN_RESULTS,
                        KnowledgeSettings.MAX_RESULTS, SearchKnowledge.MAX_QUESTION));
    }

    record SettingsView(String model, int passageTokens, int overlapTurns, int results, double lowestMatch,
            boolean titleInFront, long revision, List<String> models, Limits limits) {
    }

    record Limits(int minPassageTokens, int maxPassageTokens, int maxOverlapTurns, int minResults, int maxResults,
            int maxQuestion) {
    }

    record SettingsRequest(@NotNull @Size(max = 100) String model, int passageTokens, int overlapTurns, int results,
            double lowestMatch, boolean titleInFront, long revision) {
    }

    record Searched(boolean searched) {
    }

    record Question(@NotNull @Size(max = SearchKnowledge.MAX_QUESTION) String question) {

        @Override
        public String toString() {
            return "Question[" + (question == null ? 0 : question.length()) + " characters]";
        }
    }
}
