package com.conxist.agents.adapter.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.agents.application.AgentRepository;
import com.conxist.agents.domain.Agent;
import com.conxist.agents.domain.AgentStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcAgentRepository implements AgentRepository {

    private static final String COLUMNS = """
            id, workspace_id, definition::text as definition, revision, status, created_at, updated_at""";

    private final JdbcClient jdbc;
    private final JsonAgentDefinitions definitions = new JsonAgentDefinitions();

    JdbcAgentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertIfNameFree(Agent agent) {
        return jdbc.sql("""
                insert into agents (id, workspace_id, name, status, definition, revision, created_at, updated_at)
                values (:id, :workspaceId, :name, :status, cast(:definition as jsonb), :revision, :createdAt,
                        :updatedAt)
                on conflict do nothing
                """)
                .param("id", agent.id())
                .param("workspaceId", agent.workspaceId())
                .param("name", agent.definition().name())
                .param("status", agent.status().name())
                .param("definition", definitions.write(agent.definition()))
                .param("revision", agent.revision())
                .param("createdAt", Timestamp.from(agent.createdAt()))
                .param("updatedAt", Timestamp.from(agent.updatedAt()))
                .update() == 1;
    }

    @Override
    public boolean update(Agent agent, long expectedRevision) {
        return jdbc.sql("""
                update agents set name = :name, status = :status, definition = cast(:definition as jsonb),
                       revision = :revision, updated_at = :updatedAt
                where id = :id and workspace_id = :workspaceId and revision = :expectedRevision
                """)
                .param("id", agent.id())
                .param("workspaceId", agent.workspaceId())
                .param("name", agent.definition().name())
                .param("status", agent.status().name())
                .param("definition", definitions.write(agent.definition()))
                .param("revision", agent.revision())
                .param("updatedAt", Timestamp.from(agent.updatedAt()))
                .param("expectedRevision", expectedRevision)
                .update() == 1;
    }

    @Override
    public boolean delete(UUID workspaceId, UUID agentId, long expectedRevision) {
        return jdbc.sql("delete from agents where id = :id and workspace_id = :workspaceId and revision = :revision")
                .param("id", agentId)
                .param("workspaceId", workspaceId)
                .param("revision", expectedRevision)
                .update() == 1;
    }

    @Override
    public Optional<Agent> find(UUID workspaceId, UUID agentId) {
        return jdbc.sql("select " + COLUMNS + " from agents where id = :id and workspace_id = :workspaceId")
                .param("id", agentId)
                .param("workspaceId", workspaceId)
                .query((row, rowNumber) -> agent(row))
                .optional();
    }

    @Override
    public List<Agent> findAll(UUID workspaceId) {
        return jdbc.sql("select " + COLUMNS + " from agents where workspace_id = :workspaceId"
                        + " order by updated_at desc, id")
                .param("workspaceId", workspaceId)
                .query((row, rowNumber) -> agent(row))
                .list();
    }

    @Override
    public boolean nameTaken(UUID workspaceId, String name, UUID except) {
        return jdbc.sql("""
                select exists(select 1 from agents
                              where workspace_id = :workspaceId and lower(name) = lower(:name) and id <> :except)
                """)
                .param("workspaceId", workspaceId)
                .param("name", name)
                .param("except", except)
                .query(Boolean.class)
                .single();
    }

    private Agent agent(ResultSet row) throws SQLException {
        return new Agent(row.getObject("id", UUID.class), row.getObject("workspace_id", UUID.class),
                definitions.read(row.getString("definition")), row.getLong("revision"),
                AgentStatus.valueOf(row.getString("status")), row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }
}
