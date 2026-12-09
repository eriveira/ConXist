package com.conxist.flows.adapter.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.flows.application.FlowVersionRepository;
import com.conxist.flows.domain.FlowVersion;
import com.conxist.platform.Conflict;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Flow versions in PostgreSQL (V41). */
@Repository
class JdbcFlowVersionRepository implements FlowVersionRepository {

    private static final String COLUMNS = """
            flow_id, workspace_id, number, graph::text as graph, note, published_at""";

    private final JdbcClient jdbc;
    private final JsonFlowGraphs graphs = new JsonFlowGraphs();

    JdbcFlowVersionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(FlowVersion version) {
        try {
            jdbc.sql("""
                    insert into flow_versions (flow_id, workspace_id, number, graph, note, published_at)
                    values (:flowId, :workspaceId, :number, cast(:graph as jsonb), :note, :publishedAt)
                    """)
                    .param("flowId", version.flowId())
                    .param("workspaceId", version.workspaceId())
                    .param("number", version.number())
                    .param("graph", graphs.write(version.graph()))
                    .param("note", version.note())
                    .param("publishedAt", Timestamp.from(version.publishedAt()))
                    .update();
        } catch (DuplicateKeyException taken) {
            throw new Conflict("flow.changed", "This flow was published in another tab. Reload to see the latest.");
        }
    }

    @Override
    public Optional<FlowVersion> live(UUID workspaceId, UUID flowId) {
        return jdbc.sql("select " + COLUMNS + " from flow_versions where workspace_id = :workspaceId"
                        + " and flow_id = :flowId order by number desc limit 1")
                .param("workspaceId", workspaceId)
                .param("flowId", flowId)
                .query((row, n) -> version(row))
                .optional();
    }

    @Override
    public Map<UUID, FlowVersion> live(UUID workspaceId) {
        Map<UUID, FlowVersion> live = new LinkedHashMap<>();
        jdbc.sql("select distinct on (flow_id) " + COLUMNS + " from flow_versions where workspace_id = :workspaceId"
                        + " order by flow_id, number desc")
                .param("workspaceId", workspaceId)
                .query((row, n) -> version(row))
                .list()
                .forEach(version -> live.put(version.flowId(), version));
        return live;
    }

    @Override
    public Optional<FlowVersion> find(UUID workspaceId, UUID flowId, int number) {
        return jdbc.sql("select " + COLUMNS + " from flow_versions where workspace_id = :workspaceId"
                        + " and flow_id = :flowId and number = :number")
                .param("workspaceId", workspaceId)
                .param("flowId", flowId)
                .param("number", number)
                .query((row, n) -> version(row))
                .optional();
    }

    @Override
    public List<Published> list(UUID workspaceId, UUID flowId) {
        return jdbc.sql("select number, note, published_at from flow_versions where workspace_id = :workspaceId"
                        + " and flow_id = :flowId order by number desc limit :listed")
                .param("workspaceId", workspaceId)
                .param("flowId", flowId)
                .param("listed", LISTED)
                .query((row, n) -> new Published(row.getInt("number"), row.getString("note"),
                        row.getTimestamp("published_at").toInstant()))
                .list();
    }

    @Override
    public Map<Integer, Integer> runCounts(UUID workspaceId, UUID flowId) {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        jdbc.sql("""
                select version, count(*) as runs from flow_runs
                where workspace_id = :workspaceId and flow_id = :flowId and version is not null group by version
                """)
                .param("workspaceId", workspaceId)
                .param("flowId", flowId)
                .query((row, n) -> Map.entry(row.getInt("version"), row.getInt("runs")))
                .list()
                .forEach(entry -> counts.put(entry.getKey(), entry.getValue()));
        return counts;
    }

    private FlowVersion version(ResultSet row) throws SQLException {
        return new FlowVersion(row.getObject("flow_id", UUID.class), row.getObject("workspace_id", UUID.class),
                row.getInt("number"), graphs.read(row.getString("graph")), row.getString("note"),
                row.getTimestamp("published_at").toInstant());
    }
}
