package com.conxist.connectors.adapter.persistence;

import java.util.UUID;
import com.conxist.platform.WorkspaceData;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A deleted workspace's MCP servers, integrations and storage connection, with their sealed sign-ins and keys. */
@Repository
class JdbcConnectorsWorkspaceData implements WorkspaceData {

    private final JdbcClient jdbc;

    JdbcConnectorsWorkspaceData(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int order() {
        return 60;
    }

    @Override
    public void deleteAll(UUID workspaceId) {
        jdbc.sql("delete from mcp_servers where workspace_id = :id").param("id", workspaceId).update();
        jdbc.sql("delete from integrations where workspace_id = :id").param("id", workspaceId).update();
        jdbc.sql("delete from storage_connections where workspace_id = :id").param("id", workspaceId).update();
        jdbc.sql("delete from storage_agent_tools where workspace_id = :id").param("id", workspaceId).update();
        jdbc.sql("delete from storage_agent_folders where workspace_id = :id").param("id", workspaceId).update();
        jdbc.sql("delete from storage_tuga_tools where workspace_id = :id").param("id", workspaceId).update();
    }
}
