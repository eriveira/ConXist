package com.conxist.capture.adapter.persistence;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import com.conxist.capture.application.FileStore;
import com.conxist.platform.WorkspaceData;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Everything Capture keeps for a deleted workspace: meetings and their text, Plaud sign-ins, connections and sealed
 * tokens, picks, syncs and recorder keys, before the sources module deletes the sources these point at; then, once
 * that has committed, the stored files.
 */
@Repository
class JdbcCaptureWorkspaceData implements WorkspaceData {

    /** Children before what they point at. */
    private static final List<String> TABLES = List.of("deleted_recordings", "plaud_recording_picks",
            "plaud_account_tokens", "plaud_account_connections", "plaud_team_connections", "plaud_sign_ins",
            "source_syncs", "captured_documents", "reading_folders", "recorder_keys");

    private final JdbcClient jdbc;
    private final FileStore files;
    /** Each deleted workspace's file removal, readied while its uploads' keys and storage can still be read. */
    private final Map<UUID, Runnable> removals = new ConcurrentHashMap<>();

    JdbcCaptureWorkspaceData(JdbcClient jdbc, FileStore files) {
        this.jdbc = jdbc;
        this.files = files;
    }

    @Override
    public int order() {
        return 20;
    }

    @Override
    public void deleteAll(UUID workspaceId) {
        List<String> keys = jdbc.sql("select origin_reference from captured_documents where workspace_id = :id"
                        + " and origin = 'UPLOAD'")
                .param("id", workspaceId).query(String.class).list();
        removals.put(workspaceId, files.workspaceRemoval(workspaceId, keys));
        // A rolled-back deletion never reaches afterDeleted: drop the readied removal, and the storage key it holds.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        removals.remove(workspaceId);
                    }
                }
            });
        }
        TABLES.forEach(table -> jdbc.sql("delete from " + table + " where workspace_id = :id")
                .param("id", workspaceId).update());
    }

    @Override
    public void afterDeleted(UUID workspaceId) {
        Runnable removal = removals.remove(workspaceId);
        if (removal == null) {
            files.deleteWorkspace(workspaceId);
        } else {
            removal.run();
        }
    }
}
