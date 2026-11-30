package com.conxist.connectors.adapter.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.application.AgentStorageRepository;
import com.conxist.connectors.domain.AgentFolder;
import com.conxist.connectors.domain.StorageTool;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** What a workspace lets agents do in its storage (ADR 0037), in {@code storage_agent_tools} and
 * {@code _folders}, and which storage tools Tuga reads with (ADR 0040), in {@code storage_tuga_tools}. */
@Repository
public class JdbcAgentStorageRepository implements AgentStorageRepository {

    private final JdbcClient jdbc;

    public JdbcAgentStorageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<List<StorageTool>> tools(UUID workspaceId) {
        return jdbc.sql("select tools from storage_agent_tools where workspace_id = :workspaceId")
                .param("workspaceId", workspaceId)
                .query((row, number) -> Arrays.stream((String[]) row.getArray("tools").getArray())
                        .map(StorageTool::of).flatMap(Optional::stream).toList())
                .optional();
    }

    @Override
    public void saveTools(UUID workspaceId, List<StorageTool> tools, Instant at) {
        jdbc.sql("""
                insert into storage_agent_tools (workspace_id, tools, updated_at) values (:workspaceId, :tools, :at)
                on conflict (workspace_id) do update set tools = excluded.tools, updated_at = excluded.updated_at
                """)
                .param("workspaceId", workspaceId)
                .param("tools", tools.stream().map(StorageTool::id).toArray(String[]::new))
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public List<StorageTool> tugaTools(UUID workspaceId) {
        return jdbc.sql("select tools from storage_tuga_tools where workspace_id = :workspaceId")
                .param("workspaceId", workspaceId)
                .query((row, number) -> Arrays.stream((String[]) row.getArray("tools").getArray())
                        .map(StorageTool::of).flatMap(Optional::stream).toList())
                .optional().orElse(List.of());
    }

    @Override
    public void saveTugaTools(UUID workspaceId, List<StorageTool> tools, Instant at) {
        jdbc.sql("""
                insert into storage_tuga_tools (workspace_id, tools, updated_at) values (:workspaceId, :tools, :at)
                on conflict (workspace_id) do update set tools = excluded.tools, updated_at = excluded.updated_at
                """)
                .param("workspaceId", workspaceId)
                .param("tools", tools.stream().map(StorageTool::id).toArray(String[]::new))
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public List<AgentFolder> folders(UUID workspaceId) {
        return jdbc.sql("select path, writable from storage_agent_folders where workspace_id = :workspaceId order by path")
                .param("workspaceId", workspaceId)
                .query((row, number) -> new AgentFolder(row.getString("path"), row.getBoolean("writable")))
                .list();
    }

    @Override
    public void saveFolder(UUID workspaceId, AgentFolder folder, Instant at) {
        jdbc.sql("""
                insert into storage_agent_folders (workspace_id, path, writable, added_at)
                values (:workspaceId, :path, :writable, :at)
                on conflict (workspace_id, path) do update set writable = excluded.writable,
                    tuga_writable = storage_agent_folders.tuga_writable and excluded.writable
                """)
                .param("workspaceId", workspaceId)
                .param("path", folder.path())
                .param("writable", folder.writable())
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public boolean deleteFolder(UUID workspaceId, String path) {
        return jdbc.sql("delete from storage_agent_folders where workspace_id = :workspaceId and path = :path")
                .param("workspaceId", workspaceId)
                .param("path", path)
                .update() > 0;
    }

    @Override
    public List<String> tugaWriteFolders(UUID workspaceId) {
        return jdbc.sql("select path from storage_agent_folders where workspace_id = :workspaceId and tuga_writable"
                        + " order by path")
                .param("workspaceId", workspaceId)
                .query(String.class)
                .list();
    }

    @Override
    public boolean setTugaWritable(UUID workspaceId, String path, boolean on) {
        return jdbc.sql("update storage_agent_folders set tuga_writable = :on"
                        + " where workspace_id = :workspaceId and path = :path and writable")
                .param("workspaceId", workspaceId)
                .param("path", path)
                .param("on", on)
                .update() > 0;
    }
}
