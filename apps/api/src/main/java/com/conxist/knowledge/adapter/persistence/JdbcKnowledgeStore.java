package com.conxist.knowledge.adapter.persistence;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.conxist.knowledge.application.KnowledgeStore;
import com.conxist.knowledge.domain.KnowledgeSettings;
import com.conxist.platform.SecretBox;
import com.conxist.platform.UnitOfWork;
import com.conxist.platform.WorkspaceData;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The knowledge tables (V46). A passage's words are sealed with the workspace and the passage's id as context, so a
 * row moved to another workspace or passage does not open; its vector is kept as pgvector's {@code vector}. A search
 * reads only the workspace's own rows and only one model's, nearest by cosine distance.
 */
@Repository
class JdbcKnowledgeStore implements KnowledgeStore, WorkspaceData {

    private static final List<String> TABLES = List.of("knowledge_passages", "knowledge_documents",
            "knowledge_sources_off", "knowledge_settings");

    private final JdbcClient jdbc;
    private final SecretBox box;
    private final UnitOfWork unitOfWork;

    JdbcKnowledgeStore(JdbcClient jdbc, SecretBox box, UnitOfWork unitOfWork) {
        this.jdbc = jdbc;
        this.box = box;
        this.unitOfWork = unitOfWork;
    }

    @Override
    public Optional<Saved> settings(UUID workspaceId) {
        return jdbc.sql("""
                select model, passage_tokens, overlap_turns, results, lowest_match, title_in_front, revision
                from knowledge_settings where workspace_id = :workspace""")
                .param("workspace", workspaceId)
                .query((row, n) -> new Saved(new KnowledgeSettings(row.getString("model"), row.getInt("passage_tokens"),
                        row.getInt("overlap_turns"), row.getInt("results"), row.getDouble("lowest_match"),
                        row.getBoolean("title_in_front")), row.getLong("revision")))
                .optional();
    }

    @Override
    public boolean saveSettings(UUID workspaceId, KnowledgeSettings settings, long revision, Instant at) {
        return jdbc.sql("""
                insert into knowledge_settings (workspace_id, model, passage_tokens, overlap_turns, results,
                    lowest_match, title_in_front, revision, updated_at)
                values (:workspace, :model, :tokens, :overlap, :results, :lowest, :title, :next, :at)
                on conflict (workspace_id) do update set model = excluded.model,
                    passage_tokens = excluded.passage_tokens, overlap_turns = excluded.overlap_turns,
                    results = excluded.results, lowest_match = excluded.lowest_match,
                    title_in_front = excluded.title_in_front, revision = excluded.revision,
                    updated_at = excluded.updated_at
                where knowledge_settings.revision = :revision""")
                .param("workspace", workspaceId).param("model", settings.model())
                .param("tokens", settings.passageTokens()).param("overlap", settings.overlapTurns())
                .param("results", settings.results()).param("lowest", settings.lowestMatch())
                .param("title", settings.titleInFront()).param("next", revision + 1).param("revision", revision)
                .param("at", Timestamp.from(at))
                .update() == 1;
    }

    @Override
    public Set<UUID> sourcesOff(UUID workspaceId) {
        return new HashSet<>(jdbc.sql("select source_id from knowledge_sources_off where workspace_id = :workspace")
                .param("workspace", workspaceId).query(UUID.class).list());
    }

    @Override
    public void setSearched(UUID workspaceId, UUID sourceId, boolean searched) {
        jdbc.sql(searched
                        ? "delete from knowledge_sources_off where workspace_id = :workspace and source_id = :source"
                        : """
                        insert into knowledge_sources_off (workspace_id, source_id) values (:workspace, :source)
                        on conflict do nothing""")
                .param("workspace", workspaceId).param("source", sourceId).update();
    }

    @Override
    public Map<UUID, Indexed> indexed(UUID workspaceId) {
        Map<UUID, Indexed> indexed = new HashMap<>();
        jdbc.sql("""
                select document_id, source_id, recipe, failures, problem, indexed_at from knowledge_documents
                where workspace_id = :workspace""")
                .param("workspace", workspaceId)
                .query((row, n) -> new Indexed(row.getObject("document_id", UUID.class),
                        row.getObject("source_id", UUID.class), row.getString("recipe"), row.getInt("failures"),
                        row.getString("problem"), row.getTimestamp("indexed_at").toInstant()))
                .list().forEach(row -> indexed.put(row.documentId(), row));
        return indexed;
    }

    @Override
    public Map<UUID, Integer> passagesBySource(UUID workspaceId) {
        Map<UUID, Integer> counts = new HashMap<>();
        jdbc.sql("select source_id, count(*) as n from knowledge_passages where workspace_id = :workspace group by 1")
                .param("workspace", workspaceId)
                .query((row, n) -> Map.entry(row.getObject("source_id", UUID.class), row.getInt("n")))
                .list().forEach(entry -> counts.put(entry.getKey(), entry.getValue()));
        return counts;
    }

    @Override
    public Map<String, Integer> passagesByModel(UUID workspaceId) {
        Map<String, Integer> counts = new HashMap<>();
        jdbc.sql("select model, count(*) as n from knowledge_passages where workspace_id = :workspace group by 1")
                .param("workspace", workspaceId)
                .query((row, n) -> Map.entry(row.getString("model"), row.getInt("n")))
                .list().forEach(entry -> counts.put(entry.getKey(), entry.getValue()));
        return counts;
    }

    @Override
    public void replace(UUID workspaceId, UUID sourceId, UUID documentId, String recipe, String model,
            List<Vectored> passages, Instant at) {
        unitOfWork.inTransaction(() -> {
            jdbc.sql("delete from knowledge_passages where workspace_id = :workspace and document_id = :document")
                    .param("workspace", workspaceId).param("document", documentId).update();
            // A person may have turned the source off while the pass embedded: what they left out is not written back.
            boolean off = jdbc.sql("select count(*) from knowledge_sources_off where workspace_id = :workspace"
                    + " and source_id = :source").param("workspace", workspaceId).param("source", sourceId)
                    .query(Long.class).single() > 0;
            if (off) {
                return null;
            }
            for (Vectored vectored : passages) {
                UUID id = UUID.randomUUID();
                jdbc.sql("""
                        insert into knowledge_passages (id, workspace_id, source_id, document_id, ordinal, starts_at,
                            ends_at, model, text_sealed, embedding)
                        values (:id, :workspace, :source, :document, :ordinal, :from, :to, :model, :text,
                            cast(:vector as vector))""")
                        .param("id", id).param("workspace", workspaceId).param("source", sourceId)
                        .param("document", documentId).param("ordinal", vectored.passage().ordinal())
                        .param("from", vectored.passage().from()).param("to", vectored.passage().to())
                        .param("model", model).param("text", seal(workspaceId, id, vectored.passage().text()))
                        .param("vector", literal(vectored.vector()))
                        .update();
            }
            upsert(workspaceId, sourceId, documentId, recipe, null, at);
            return null;
        });
    }

    @Override
    public void failed(UUID workspaceId, UUID sourceId, UUID documentId, String recipe, String problem, Instant at) {
        upsert(workspaceId, sourceId, documentId, recipe, problem, at);
    }

    /** A failure with the same recipe counts once more; anything else starts the count again. */
    private void upsert(UUID workspaceId, UUID sourceId, UUID documentId, String recipe, String problem, Instant at) {
        jdbc.sql("""
                insert into knowledge_documents (workspace_id, document_id, source_id, recipe, failures, problem,
                    indexed_at)
                values (:workspace, :document, :source, :recipe, :failures, :problem, :at)
                on conflict (workspace_id, document_id) do update set source_id = excluded.source_id,
                    recipe = excluded.recipe, problem = excluded.problem, indexed_at = excluded.indexed_at,
                    failures = case when excluded.problem is null then 0
                        when knowledge_documents.recipe = excluded.recipe then knowledge_documents.failures + 1
                        else 1 end""")
                .param("workspace", workspaceId).param("document", documentId).param("source", sourceId)
                .param("recipe", recipe).param("failures", problem == null ? 0 : 1).param("problem", problem)
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public void forget(UUID workspaceId, UUID documentId) {
        jdbc.sql("delete from knowledge_documents where workspace_id = :workspace and document_id = :document")
                .param("workspace", workspaceId).param("document", documentId).update();
    }

    @Override
    public void forgetAll(UUID workspaceId) {
        jdbc.sql("delete from knowledge_documents where workspace_id = :workspace")
                .param("workspace", workspaceId).update();
    }

    @Override
    public void deleteDocument(UUID workspaceId, UUID documentId) {
        unitOfWork.inTransaction(() -> {
            jdbc.sql("delete from knowledge_passages where workspace_id = :workspace and document_id = :document")
                    .param("workspace", workspaceId).param("document", documentId).update();
            forget(workspaceId, documentId);
            return null;
        });
    }

    @Override
    public void deleteSource(UUID workspaceId, UUID sourceId) {
        unitOfWork.inTransaction(() -> {
            jdbc.sql("delete from knowledge_passages where workspace_id = :workspace and source_id = :source")
                    .param("workspace", workspaceId).param("source", sourceId).update();
            jdbc.sql("delete from knowledge_documents where workspace_id = :workspace and source_id = :source")
                    .param("workspace", workspaceId).param("source", sourceId).update();
            return null;
        });
    }

    @Override
    public List<Hit> nearest(UUID workspaceId, String model, float[] vector, int limit, double lowest) {
        return jdbc.sql("""
                select id, source_id, document_id, starts_at, ends_at, text_sealed,
                    1 - (embedding <=> cast(:vector as vector)) as score
                from knowledge_passages where workspace_id = :workspace and model = :model
                    and source_id not in (select source_id from knowledge_sources_off where workspace_id = :workspace)
                order by embedding <=> cast(:vector as vector) limit :limit""")
                .param("vector", literal(vector)).param("workspace", workspaceId).param("model", model)
                .param("limit", limit)
                .query((row, n) -> new Hit(row.getObject("source_id", UUID.class),
                        row.getObject("document_id", UUID.class), row.getString("starts_at"),
                        row.getString("ends_at"),
                        open(workspaceId, row.getObject("id", UUID.class), row.getBytes("text_sealed")),
                        row.getDouble("score")))
                .list().stream().filter(hit -> hit.score() >= lowest).toList();
    }

    @Override
    public int order() {
        return 15;
    }

    @Override
    public void deleteAll(UUID workspaceId) {
        TABLES.forEach(table -> jdbc.sql("delete from " + table + " where workspace_id = :id")
                .param("id", workspaceId).update());
    }

    private byte[] seal(UUID workspaceId, UUID passageId, String text) {
        return box.seal(text.getBytes(StandardCharsets.UTF_8), context(workspaceId, passageId));
    }

    private String open(UUID workspaceId, UUID passageId, byte[] sealed) {
        return new String(box.open(sealed, context(workspaceId, passageId)), StandardCharsets.UTF_8);
    }

    private static byte[] context(UUID workspaceId, UUID passageId) {
        return ("knowledge/" + workspaceId + "/" + passageId).getBytes(StandardCharsets.UTF_8);
    }

    /** pgvector's text form, such as {@code [0.1,-0.2]}. */
    static String literal(float[] vector) {
        StringBuilder text = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                text.append(',');
            }
            text.append(vector[i]);
        }
        return text.append(']').toString();
    }
}
