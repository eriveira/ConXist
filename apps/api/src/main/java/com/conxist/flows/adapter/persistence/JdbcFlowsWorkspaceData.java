package com.conxist.flows.adapter.persistence;

import java.util.UUID;
import com.conxist.platform.WorkspaceData;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A deleted workspace's flows. */
@Repository
class JdbcFlowsWorkspaceData implements WorkspaceData {

    private final JdbcClient jdbc;

    JdbcFlowsWorkspaceData(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Flows name agents, so they go before them. */
    @Override
    public int order() {
        return 35;
    }

    @Override
    public void deleteAll(UUID workspaceId) {
        jdbc.sql("delete from flows where workspace_id = :id").param("id", workspaceId).update();
    }
}
