package com.conxist.connectors.adapter.persistence;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.application.StorageRepository;
import com.conxist.connectors.domain.StorageConnection;
import com.conxist.platform.SecretBox;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** A workspace's storage connection (ADR 0033), its secret sealed by the platform's SecretBox and bound to its row. */
@Repository
public class JdbcStorageRepository implements StorageRepository {

    private static final String COLUMNS = "id, workspace_id, account_id, bucket, folder, access_key_id, secret_ending,"
            + " added_at, checked_at";

    private final JdbcClient jdbc;
    private final SecretBox box;

    public JdbcStorageRepository(JdbcClient jdbc, SecretBox box) {
        this.jdbc = jdbc;
        this.box = box;
    }

    @Override
    public Optional<StorageConnection> find(UUID workspaceId) {
        return jdbc.sql("select " + COLUMNS + " from storage_connections where workspace_id = :workspaceId")
                .param("workspaceId", workspaceId)
                .query((row, number) -> new StorageConnection(row.getObject("id", UUID.class),
                        row.getObject("workspace_id", UUID.class), row.getString("account_id"), row.getString("bucket"),
                        row.getString("folder"), row.getString("access_key_id"), row.getString("secret_ending"),
                        row.getTimestamp("added_at").toInstant(), row.getTimestamp("checked_at").toInstant()))
                .optional();
    }

    @Override
    public Optional<String> secret(UUID workspaceId, UUID connectionId) {
        return jdbc.sql("select secret_sealed from storage_connections where workspace_id = :workspaceId and id = :id")
                .param("workspaceId", workspaceId)
                .param("id", connectionId)
                .query(byte[].class)
                .optional()
                .map(sealed -> new String(box.open(sealed, context(workspaceId, connectionId)), StandardCharsets.UTF_8));
    }

    @Override
    @Transactional
    public boolean save(StorageConnection connection, String secret, boolean replace) {
        if (replace) {
            jdbc.sql("delete from storage_connections where workspace_id = :workspaceId")
                    .param("workspaceId", connection.workspaceId())
                    .update();
        }
        try {
            insert(connection, secret);
            return true;
        } catch (DuplicateKeyException taken) {
            return false;
        }
    }

    @Override
    public boolean markChecked(UUID workspaceId, UUID connectionId, Instant at) {
        return jdbc.sql("update storage_connections set checked_at = :at where workspace_id = :workspaceId and id = :id")
                .param("at", Timestamp.from(at))
                .param("workspaceId", workspaceId)
                .param("id", connectionId)
                .update() > 0;
    }

    private void insert(StorageConnection connection, String secret) {
        jdbc.sql("""
                insert into storage_connections (id, workspace_id, kind, account_id, bucket, folder, access_key_id,
                        secret_ending, secret_sealed, added_at, checked_at)
                values (:id, :workspaceId, 'R2', :accountId, :bucket, :folder, :accessKeyId, :secretEnding, :sealed,
                        :addedAt, :checkedAt)
                """)
                .param("id", connection.id())
                .param("workspaceId", connection.workspaceId())
                .param("accountId", connection.accountId())
                .param("bucket", connection.bucket())
                .param("folder", connection.folder())
                .param("accessKeyId", connection.accessKeyId())
                .param("secretEnding", connection.secretEnding())
                .param("sealed", box.seal(secret.getBytes(StandardCharsets.UTF_8),
                        context(connection.workspaceId(), connection.id())), Types.BINARY)
                .param("addedAt", Timestamp.from(connection.addedAt()))
                .param("checkedAt", Timestamp.from(connection.checkedAt()))
                .update();
    }

    @Override
    public boolean delete(UUID workspaceId) {
        return jdbc.sql("delete from storage_connections where workspace_id = :workspaceId")
                .param("workspaceId", workspaceId)
                .update() > 0;
    }

    /** What a sealed secret is bound to, so it opens only in its own row. */
    private static byte[] context(UUID workspaceId, UUID connectionId) {
        return ("storage-secret:" + workspaceId + ":" + connectionId).getBytes(StandardCharsets.UTF_8);
    }
}
