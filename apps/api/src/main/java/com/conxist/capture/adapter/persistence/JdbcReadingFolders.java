package com.conxist.capture.adapter.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.conxist.capture.application.ReadingFolderRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The folders agents can read (ADR 0038), one per upload source ({@code reading_folders}, V36). */
@Repository
class JdbcReadingFolders implements ReadingFolderRepository {

    private static final String COLUMNS = "source_id, workspace_id, folder, reading";

    private final JdbcClient jdbc;

    JdbcReadingFolders(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Folder> byFolder(UUID workspaceId, String folder) {
        return jdbc.sql("select " + COLUMNS + " from reading_folders where workspace_id = :workspaceId and folder = :folder")
                .param("workspaceId", workspaceId).param("folder", folder)
                .query(JdbcReadingFolders::toFolder).optional();
    }

    @Override
    public Optional<Folder> bySource(UUID workspaceId, UUID sourceId) {
        return jdbc.sql("select " + COLUMNS + " from reading_folders where workspace_id = :workspaceId and source_id = :sourceId")
                .param("workspaceId", workspaceId).param("sourceId", sourceId)
                .query(JdbcReadingFolders::toFolder).optional();
    }

    @Override
    public List<Folder> byFolders(UUID workspaceId, Collection<String> folders) {
        if (folders.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("select " + COLUMNS + " from reading_folders where workspace_id = :workspaceId and folder in (:folders)")
                .param("workspaceId", workspaceId).param("folders", List.copyOf(folders))
                .query(JdbcReadingFolders::toFolder).list();
    }

    @Override
    public List<Folder> reading(UUID workspaceId) {
        return jdbc.sql("select " + COLUMNS + " from reading_folders where workspace_id = :workspaceId and reading order by folder")
                .param("workspaceId", workspaceId).query(JdbcReadingFolders::toFolder).list();
    }

    @Override
    public void save(Folder folder, Instant at) {
        jdbc.sql("""
                insert into reading_folders (source_id, workspace_id, folder, reading, changed_at)
                values (:sourceId, :workspaceId, :folder, :reading, :at)
                on conflict (source_id) do update set reading = excluded.reading, changed_at = excluded.changed_at
                """)
                .param("sourceId", folder.sourceId()).param("workspaceId", folder.workspaceId())
                .param("folder", folder.folder()).param("reading", folder.reading()).param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public void saveIfNew(Folder folder, Instant at) {
        jdbc.sql("""
                insert into reading_folders (source_id, workspace_id, folder, reading, changed_at)
                values (:sourceId, :workspaceId, :folder, :reading, :at)
                on conflict do nothing
                """)
                .param("sourceId", folder.sourceId()).param("workspaceId", folder.workspaceId())
                .param("folder", folder.folder()).param("reading", folder.reading()).param("at", Timestamp.from(at))
                .update();
    }

    private static Folder toFolder(java.sql.ResultSet row, int n) throws java.sql.SQLException {
        return new Folder(row.getObject("source_id", UUID.class), row.getObject("workspace_id", UUID.class),
                row.getString("folder"), row.getBoolean("reading"));
    }
}
