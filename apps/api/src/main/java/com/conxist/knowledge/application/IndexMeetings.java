package com.conxist.knowledge.application;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.conxist.capture.DocumentOrigin;
import com.conxist.capture.MeetingLibrary;
import com.conxist.knowledge.Embedder;
import com.conxist.knowledge.domain.KnowledgeSettings;
import com.conxist.knowledge.domain.Passages;
import com.conxist.platform.CurrentWorkspace;
import com.conxist.sources.Provider;
import com.conxist.sources.SourceCatalog;
import com.conxist.sources.SourceSummary;

/**
 * Keeps the current workspace's index in step with its kept meetings (ADR 0070). Each pass compares the meetings of the
 * sources it searches with what is indexed: a meeting that is new, edited, or indexed with other settings is indexed
 * (a few per pass), and the passages of a meeting or source that is gone are deleted. A meeting that fails three times
 * waits for Re-index. Nothing happens while no embedding model is connected. Meetings' words are never logged.
 */
public final class IndexMeetings {

    private static final System.Logger log = System.getLogger(IndexMeetings.class.getName());
    /** A meeting that failed this often is left until Re-index, so one bad meeting never costs a call every pass. */
    static final int MAX_FAILURES = 3;
    /** The most passages sent in one call to the embedding model. */
    static final int PER_CALL = 64;

    private final KnowledgeStore store;
    private final SourceCatalog sources;
    private final MeetingLibrary library;
    private final Embedder embedder;
    private final WorkspaceKnowledge settings;
    private final CurrentWorkspace workspace;
    private final Clock clock;
    private final int perPass;
    /** Why the last pass of each workspace stopped, when the provider failed; shown in the pop-up. */
    private final Map<UUID, String> stopped = new ConcurrentHashMap<>();

    /** @param perPass the most meetings one pass indexes */
    /** Problem codes the app turns into words in the person's language (never a provider's own text). */
    static final String STOPPED = "knowledge.index-stopped";
    static final String FAILED = "knowledge.index-failed";
    static final String UNREADABLE = "knowledge.index-unreadable";

    public IndexMeetings(KnowledgeStore store, SourceCatalog sources, MeetingLibrary library, Embedder embedder,
            WorkspaceKnowledge settings, CurrentWorkspace workspace, Clock clock, int perPass) {
        this.store = store;
        this.sources = sources;
        this.library = library;
        this.embedder = embedder;
        this.settings = settings;
        this.workspace = workspace;
        this.clock = clock;
        this.perPass = perPass;
    }

    /** One pass for the current workspace; how many meetings it indexed. */
    public int pass() {
        UUID workspaceId = workspace.id();
        KnowledgeSettings current = settings.saved().settings();
        Plan plan = plan(current);
        plan.gone().forEach(id -> store.deleteDocument(workspaceId, id));
        if (!embedder.ready() || plan.waiting().isEmpty()) {
            return 0;
        }
        int done = 0;
        for (MeetingLibrary.Entry meeting : plan.waiting().subList(0, Math.min(perPass, plan.waiting().size()))) {
            try {
                if (index(workspaceId, meeting, current)) {
                    done++;
                }
            } catch (Embedder.Failure failure) {
                // The provider, not the meeting: stop the pass and try again on the next one.
                stopped.put(workspaceId, STOPPED);
                log.log(System.Logger.Level.WARNING, "Indexing workspace {0} stopped: {1}", workspaceId,
                        failure.getMessage());
                return done;
            } catch (RuntimeException failure) {
                store.failed(workspaceId, meeting.sourceId(), meeting.id(), current.recipe(),
                        FAILED, clock.instant());
                log.log(System.Logger.Level.WARNING, "Indexing meeting {0} of workspace {1} failed: {2}", meeting.id(),
                        workspaceId, failure.getClass().getSimpleName());
            }
        }
        stopped.remove(workspaceId);
        return done;
    }

    private boolean index(UUID workspaceId, MeetingLibrary.Entry meeting, KnowledgeSettings current) {
        MeetingLibrary.Text text = library.read(meeting.sourceId(), meeting.id()).orElse(null);
        if (text == null) {
            // Kept as a failure, so a meeting ConXist can't read stops being tried after a few passes.
            store.failed(workspaceId, meeting.sourceId(), meeting.id(), current.recipe(),
                    UNREADABLE, clock.instant());
            return false;
        }
        List<Passages.Passage> passages = Passages.of(text.text(),
                Passages.header(meeting.title(), meeting.recordedAt()), current);
        List<KnowledgeStore.Vectored> vectored = new ArrayList<>();
        for (int from = 0; from < passages.size(); from += PER_CALL) {
            List<Passages.Passage> part = passages.subList(from, Math.min(passages.size(), from + PER_CALL));
            List<float[]> vectors = embedder.embed(current.model(), part.stream().map(Passages.Passage::embedded)
                    .toList());
            for (int i = 0; i < part.size(); i++) {
                vectored.add(new KnowledgeStore.Vectored(part.get(i), vectors.get(i)));
            }
        }
        store.replace(workspaceId, meeting.sourceId(), meeting.id(), current.recipe(), current.model(), vectored,
                clock.instant());
        log.log(System.Logger.Level.INFO, "Indexed meeting {0} of workspace {1}: {2} passages with {3}", meeting.id(),
                workspaceId, vectored.size(), current.model());
        return true;
    }

    /** Where the current workspace's index stands, for the Knowledge page's pop-up. */
    public Status status() {
        UUID workspaceId = workspace.id();
        KnowledgeSettings current = settings.saved().settings();
        Plan plan = plan(current);
        Map<UUID, KnowledgeStore.Indexed> indexed = store.indexed(workspaceId);
        Map<UUID, Integer> passages = store.passagesBySource(workspaceId);
        List<SourceStatus> bySource = new ArrayList<>();
        for (Searched source : plan.sources()) {
            int done = (int) source.meetings().stream().filter(meeting -> isDone(indexed.get(meeting.id()), current))
                    .count();
            bySource.add(new SourceStatus(source.source().id(), source.source().name(), source.searched(),
                    source.meetings().size(), done, passages.getOrDefault(source.source().id(), 0)));
        }
        List<Failed> failed = new ArrayList<>();
        for (MeetingLibrary.Entry meeting : plan.searchedMeetings()) {
            KnowledgeStore.Indexed state = indexed.get(meeting.id());
            if (state != null && state.problem() != null && state.recipe().equals(current.recipe())
                    && state.failures() >= MAX_FAILURES) {
                failed.add(new Failed(meeting.sourceId(), meeting.id(), meeting.title(), state.problem()));
            }
        }
        int total = plan.searchedMeetings().size();
        int done = (int) plan.searchedMeetings().stream()
                .filter(meeting -> isDone(indexed.get(meeting.id()), current)).count();
        return new Status(embedder.ready(), current.model(), total, done, plan.waiting().size(), List.copyOf(failed),
                stopped.get(workspaceId), List.copyOf(bySource));
    }

    private static boolean isDone(KnowledgeStore.Indexed indexed, KnowledgeSettings current) {
        return indexed != null && indexed.problem() == null && indexed.recipe().equals(current.recipe());
    }

    /**
     * @param waiting the meetings to index, newest first
     * @param gone    meetings indexed whose meeting or source is gone or no longer searched
     */
    private record Plan(List<Searched> sources, List<MeetingLibrary.Entry> searchedMeetings,
            List<MeetingLibrary.Entry> waiting, List<UUID> gone) {
    }

    private record Searched(SourceSummary source, boolean searched, List<MeetingLibrary.Entry> meetings) {
    }

    private Plan plan(KnowledgeSettings current) {
        UUID workspaceId = workspace.id();
        Set<UUID> off = store.sourcesOff(workspaceId);
        Map<UUID, KnowledgeStore.Indexed> indexed = store.indexed(workspaceId);
        List<Searched> searched = new ArrayList<>();
        Map<UUID, MeetingLibrary.Entry> meetings = new LinkedHashMap<>();
        for (SourceSummary source : sources.list()) {
            // Step 1 searches kept meetings; files in folders agents can read come next.
            if (source.provider() != Provider.PLAUD) {
                continue;
            }
            List<MeetingLibrary.Entry> kept = library.list(source.id()).stream()
                    .filter(entry -> entry.origin() == DocumentOrigin.RECORDING).toList();
            boolean on = !off.contains(source.id());
            searched.add(new Searched(source, on, kept));
            if (on) {
                kept.forEach(entry -> meetings.put(entry.id(), entry));
            }
        }
        List<MeetingLibrary.Entry> waiting = meetings.values().stream()
                .filter(meeting -> needsIndex(indexed.get(meeting.id()), current))
                .sorted(Comparator.comparing(IndexMeetings::when).reversed())
                .toList();
        List<UUID> gone = indexed.keySet().stream().filter(id -> !meetings.containsKey(id)).toList();
        return new Plan(List.copyOf(searched), List.copyOf(meetings.values()), waiting, gone);
    }

    private static boolean needsIndex(KnowledgeStore.Indexed indexed, KnowledgeSettings current) {
        if (indexed == null || !indexed.recipe().equals(current.recipe())) {
            return true;
        }
        return indexed.problem() != null && indexed.failures() < MAX_FAILURES;
    }

    private static Instant when(MeetingLibrary.Entry entry) {
        return entry.recordedAt() != null ? entry.recordedAt() : entry.capturedAt();
    }

    /**
     * @param ready   whether an embedding model is connected
     * @param waiting meetings still to index, failed ones that will be tried again among them
     * @param stopped why the last pass stopped, when the provider failed; else null
     */
    public record Status(boolean ready, String model, int meetings, int indexed, int waiting, List<Failed> failed,
            String stopped, List<SourceStatus> sources) {
    }

    public record SourceStatus(UUID sourceId, String name, boolean searched, int meetings, int indexed, int passages) {
    }

    public record Failed(UUID sourceId, UUID meetingId, String title, String problem) {
    }
}
