package com.conxist.flows.adapter.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.flows.application.FlowRepository;
import com.conxist.flows.domain.Flow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcFlowRepository implements FlowRepository {

    private static final String COLUMNS = """
            id, workspace_id, name, description, draft::text as draft, revision, created_at, updated_at""";

    private final JdbcClient jdbc;
    private final JsonFlowGraphs graphs = new JsonFlowGraphs();

    JdbcFlowRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertIfNameFree(Flow flow) {
        return jdbc.sql("""
                insert into flows (id, workspace_id, name, description, draft, revision, created_at, updated_at)
                values (:id, :workspaceId, :name, :description, cast(:draft as jsonb), :revision, :createdAt,
                        :updatedAt)
                on conflict do nothing
                """)
                .param("id", flow.id())
                .param("workspaceId", flow.workspaceId())
                .param("name", flow.name())
                .param("description", flow.description())
                .param("draft", graphs.write(flow.draft()))
                .param("revision", flow.revision())
                .param("createdAt", Timestamp.from(flow.createdAt()))
                .param("updatedAt", Timestamp.from(flow.updatedAt()))
                .update() == 1;
    }

    @Override
    public boolean update(Flow flow, long expectedRevision) {
        return jdbc.sql("""
                update flows set name = :name, description = :description, draft = cast(:draft as jsonb),
                       revision = :revision, updated_at = :updatedAt
                where id = :id and workspace_id = :workspaceId and revision = :expectedRevision
                """)
                .param("id", flow.id())
                .param("workspaceId", flow.workspaceId())
                .param("name", flow.name())
                .param("description", flow.description())
                .param("draft", graphs.write(flow.draft()))
                .param("revision", flow.revision())
                .param("updatedAt", Timestamp.from(flow.updatedAt()))
                .param("expectedRevision", expectedRevision)
                .update() == 1;
    }

    @Override
    public Optional<Flow> find(UUID workspaceId, UUID flowId) {
        return jdbc.sql("select " + COLUMNS + " from flows where id = :id and workspace_id = :workspaceId")
                .param("id", flowId)
                .param("workspaceId", workspaceId)
                .query((row, rowNumber) -> flow(row))
                .optional();
    }

    @Override
    public List<Flow> findAll(UUID workspaceId) {
        return jdbc.sql("select " + COLUMNS + " from flows where workspace_id = :workspaceId"
                        + " order by updated_at desc, id")
                .param("workspaceId", workspaceId)
                .query((row, rowNumber) -> flow(row))
                .list();
    }

    @Override
    public boolean nameTaken(UUID workspaceId, String name, UUID except) {
        return jdbc.sql("""
                select exists(select 1 from flows
                              where workspace_id = :workspaceId and lower(name) = lower(:name) and id <> :except)
                """)
                .param("workspaceId", workspaceId)
                .param("name", name)
                .param("except", except)
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean delete(UUID workspaceId, UUID flowId, long expectedRevision) {
        return jdbc.sql("delete from flows where id = :id and workspace_id = :workspaceId and revision = :revision")
                .param("id", flowId)
                .param("workspaceId", workspaceId)
                .param("revision", expectedRevision)
                .update() == 1;
    }

    private Flow flow(ResultSet row) throws SQLException {
        return new Flow(row.getObject("id", UUID.class), row.getObject("workspace_id", UUID.class),
                row.getString("name"), row.getString("description"), graphs.read(row.getString("draft")),
                row.getLong("revision"), row.getTimestamp("created_at").toInstant(),
                row.getTimestamp("updated_at").toInstant());
    }
}
