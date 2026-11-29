package com.conxist.runs.adapter.persistence;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import com.conxist.runs.application.DraftingSettingsRepository;
import com.conxist.runs.domain.DraftingSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDraftingSettingsRepository implements DraftingSettingsRepository {

    private final JdbcClient jdbc;

    JdbcDraftingSettingsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Saved> find(UUID workspaceId) {
        return jdbc.sql("""
                select enabled, provider, model, effort, draft_agents, draft_skills, writing_rules, guide,
                    guide_changed_at, revision
                from tuga_drafting where workspace_id = :workspaceId
                """)
                .param("workspaceId", workspaceId)
                .query((row, number) -> {
                    Timestamp changedAt = row.getTimestamp("guide_changed_at");
                    return new Saved(new DraftingSettings(row.getBoolean("enabled"), row.getString("provider"),
                            row.getString("model"), row.getString("effort"), row.getBoolean("draft_agents"),
                            row.getBoolean("draft_skills"), row.getString("writing_rules"), row.getString("guide"),
                            changedAt == null ? null : changedAt.toInstant()), row.getLong("revision"));
                })
                .optional();
    }

    @Override
    public boolean save(UUID workspaceId, DraftingSettings settings, long revision, Instant at) {
        Instant changedAt = settings.guideChangedAt();
        // A first save inserts revision 1 and skips a row another save just made; later saves move on only from the
        // revision they read.
        String sql = revision == 0 ? """
                insert into tuga_drafting (workspace_id, enabled, provider, model, effort, draft_agents, draft_skills,
                    writing_rules, guide, guide_changed_at, updated_at, revision)
                values (:workspaceId, :enabled, :provider, :model, :effort, :draftAgents, :draftSkills,
                    :writingRules, :guide, :guideChangedAt, :at, 1)
                on conflict (workspace_id) do nothing
                """ : """
                update tuga_drafting set enabled = :enabled, provider = :provider, model = :model, effort = :effort,
                    draft_agents = :draftAgents, draft_skills = :draftSkills, writing_rules = :writingRules,
                    guide = :guide, guide_changed_at = :guideChangedAt, updated_at = :at, revision = revision + 1
                where workspace_id = :workspaceId and revision = :revision
                """;
        return jdbc.sql(sql)
                .param("workspaceId", workspaceId)
                .param("enabled", settings.enabled())
                .param("provider", settings.provider(), Types.VARCHAR)
                .param("model", settings.model(), Types.VARCHAR)
                .param("effort", settings.effort(), Types.VARCHAR)
                .param("draftAgents", settings.draftAgents())
                .param("draftSkills", settings.draftSkills())
                .param("writingRules", settings.ownWritingRules(), Types.VARCHAR)
                .param("guide", settings.guide())
                .param("guideChangedAt", changedAt == null ? null : Timestamp.from(changedAt), Types.TIMESTAMP)
                .param("at", Timestamp.from(at))
                .param("revision", revision)
                .update() == 1;
    }
}
