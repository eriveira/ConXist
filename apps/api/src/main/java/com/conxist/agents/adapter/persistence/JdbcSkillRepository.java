package com.conxist.agents.adapter.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.agents.application.SkillRepository;
import com.conxist.agents.domain.AgentStatus;
import com.conxist.agents.domain.Skill;
import com.conxist.agents.domain.SkillSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcSkillRepository implements SkillRepository {

    private static final String COLUMNS = """
            id, workspace_id, source, definition::text as definition, revision, status, created_at, updated_at""";

    private final JdbcClient jdbc;
    private final JsonSkillDefinitions definitions = new JsonSkillDefinitions();

    JdbcSkillRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertIfNameFree(Skill skill) {
        return jdbc.sql("""
                insert into skills (id, workspace_id, source, name, status, definition, revision, created_at,
                                    updated_at)
                values (:id, :workspaceId, :source, :name, :status, cast(:definition as jsonb), :revision,
                        :createdAt, :updatedAt)
                on conflict do nothing
                """)
                .param("id", skill.id())
                .param("workspaceId", skill.workspaceId())
                .param("source", skill.source().name())
                .param("name", skill.definition().name())
                .param("status", skill.status().name())
                .param("definition", definitions.write(skill.definition()))
                .param("revision", skill.revision())
                .param("createdAt", Timestamp.from(skill.createdAt()))
                .param("updatedAt", Timestamp.from(skill.updatedAt()))
                .update() == 1;
    }

    @Override
    public boolean update(Skill skill, long expectedRevision) {
        return jdbc.sql("""
                update skills set name = :name, status = :status, definition = cast(:definition as jsonb),
                       revision = :revision, updated_at = :updatedAt
                where id = :id and workspace_id = :workspaceId and revision = :expectedRevision
                """)
                .param("id", skill.id())
                .param("workspaceId", skill.workspaceId())
                .param("name", skill.definition().name())
                .param("status", skill.status().name())
                .param("definition", definitions.write(skill.definition()))
                .param("revision", skill.revision())
                .param("updatedAt", Timestamp.from(skill.updatedAt()))
                .param("expectedRevision", expectedRevision)
                .update() == 1;
    }

    @Override
    public boolean delete(UUID workspaceId, UUID skillId, long expectedRevision) {
        return jdbc.sql("delete from skills where id = :id and workspace_id = :workspaceId and revision = :revision")
                .param("id", skillId)
                .param("workspaceId", workspaceId)
                .param("revision", expectedRevision)
                .update() == 1;
    }

    @Override
    public Optional<Skill> find(UUID workspaceId, UUID skillId) {
        return jdbc.sql("select " + COLUMNS + " from skills where id = :id and workspace_id = :workspaceId")
                .param("id", skillId)
                .param("workspaceId", workspaceId)
                .query((row, rowNumber) -> skill(row))
                .optional();
    }

    @Override
    public List<Skill> findAll(UUID workspaceId) {
        return jdbc.sql("select " + COLUMNS + " from skills where workspace_id = :workspaceId"
                        + " order by updated_at desc, id")
                .param("workspaceId", workspaceId)
                .query((row, rowNumber) -> skill(row))
                .list();
    }

    @Override
    public boolean nameTaken(UUID workspaceId, String name, UUID except) {
        return jdbc.sql("""
                select exists(select 1 from skills
                              where workspace_id = :workspaceId and lower(name) = lower(:name)
                                and (cast(:except as uuid) is null or id <> cast(:except as uuid)))
                """)
                .param("workspaceId", workspaceId)
                .param("name", name)
                .param("except", except)
                .query(Boolean.class)
                .single();
    }

    private Skill skill(ResultSet row) throws SQLException {
        return new Skill(row.getObject("id", UUID.class), row.getObject("workspace_id", UUID.class),
                SkillSource.valueOf(row.getString("source")), definitions.read(row.getString("definition")),
                row.getLong("revision"), AgentStatus.valueOf(row.getString("status")),
                row.getTimestamp("created_at").toInstant(), row.getTimestamp("updated_at").toInstant());
    }

}
