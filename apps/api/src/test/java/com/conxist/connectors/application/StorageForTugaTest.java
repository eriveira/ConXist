package com.conxist.connectors.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.AgentFiles;
import com.conxist.connectors.StoredFileLabels;
import com.conxist.connectors.domain.AgentFolder;
import com.conxist.connectors.domain.StorageConnection;
import com.conxist.connectors.domain.StorageTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tuga's way into the workspace's storage (ADR 0040), the real gate: only the read tools a person switched on for
 * Tuga, anywhere in the workspace's own folder but ConXist's own, never a write, and nothing once the storage is gone.
 */
class StorageForTugaTest {

    private static final UUID WORKSPACE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

    private final Settings settings = new Settings();
    private final Connections connections = new Connections();
    private final Objects objects = new Objects();
    private StorageForAgents files;

    @BeforeEach
    void setUp() {
        StoredFileLabels labels = new NoLabels();
        StoragePlaces places = new StoragePlaces(connections, objects, objects);
        BrowseStorage browse = new BrowseStorage(places, labels, () -> WORKSPACE, 25L * 1024 * 1024);
        files = new StorageForAgents(new AllowedAgentStorage(settings, connections, labels, () -> WORKSPACE), settings,
                connections, browse, () -> WORKSPACE);
        connections.connection = new StorageConnection(UUID.randomUUID(), WORKSPACE, "a".repeat(32), "acme-conxist",
                "conxist/", "AKIAEXAMPLEKEY12345", "9f2c", NOW, NOW);
        settings.folders.add(new AgentFolder("drafts/", true));
        settings.tools = List.of(StorageTool.LIST_FILES, StorageTool.READ_FILE, StorageTool.WRITE_FILE, StorageTool.DELETE_FILE);
        objects.content.put("conxist/" + WORKSPACE + "/drafts/plan.md", "The plan.".getBytes(StandardCharsets.UTF_8));
        objects.content.put("conxist/" + WORKSPACE + "/private/pay.md", "Salaries.".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void tuga_gets_nothing_until_a_person_switches_a_read_tool_on() {
        assertThat(files.offerToTuga()).isEmpty();
        assertRefused(files.callForTuga("read_file", Map.of("path", "drafts/plan.md")), AgentFiles.Result.NOT_ALLOWED);

        settings.tuga = List.of(StorageTool.READ_FILE);
        assertThat(files.offerToTuga()).extracting(AgentFiles.Tool::id).containsExactly("read_file");
        AgentFiles.Result read = files.callForTuga("read_file", Map.of("path", "drafts/plan.md"));
        assertThat(read.error()).isFalse();
        assertThat(read.text()).isEqualTo("The plan.");
    }

    @Test
    void tuga_never_writes_or_deletes_even_when_the_stored_switches_say_so() {
        settings.tuga = List.of(StorageTool.READ_FILE, StorageTool.WRITE_FILE, StorageTool.DELETE_FILE);

        assertThat(files.offerToTuga()).extracting(AgentFiles.Tool::id).containsExactly("read_file");
        assertRefused(files.callForTuga("write_file", Map.of("path", "drafts/new.md", "text", "Hi")), AgentFiles.Result.NOT_ALLOWED);
        assertRefused(files.callForTuga("delete_file", Map.of("path", "drafts/plan.md")), AgentFiles.Result.NOT_ALLOWED);
        assertThat(objects.content).containsKey("conxist/" + WORKSPACE + "/drafts/plan.md")
                .doesNotContainKey("conxist/" + WORKSPACE + "/drafts/new.md");
    }

    @Test
    void tuga_reads_the_whole_workspace_folder_even_with_no_agent_folders_but_never_conxists_own() {
        settings.folders.clear();
        settings.tuga = List.of(StorageTool.LIST_FILES, StorageTool.READ_FILE);
        objects.content.put("conxist/" + WORKSPACE + "/.conxist/memory.md", "Kept.".getBytes(StandardCharsets.UTF_8));

        assertThat(files.callForTuga("list_files", Map.of()).text()).contains("folder drafts/", "folder private/")
                .doesNotContain(".conxist");
        assertThat(files.callForTuga("read_file", Map.of("path", "private/pay.md")).text()).isEqualTo("Salaries.");
        assertRefused(files.callForTuga("read_file", Map.of("path", ".conxist/memory.md")), AgentFiles.Result.OUTSIDE_FOLDERS);
        assertThat(files.callForTuga("read_file", Map.of("path", "drafts/../private/pay.md")).error()).isTrue();
        assertThat(objects.content.get("conxist/" + WORKSPACE + "/.conxist/memory.md")).isNotNull();
    }

    @Test
    void a_switch_turned_off_or_a_storage_disconnected_stops_the_next_call() {
        settings.tuga = List.of(StorageTool.READ_FILE);
        assertThat(files.callForTuga("read_file", Map.of("path", "drafts/plan.md")).error()).isFalse();

        settings.tuga = List.of();
        assertRefused(files.callForTuga("read_file", Map.of("path", "drafts/plan.md")), AgentFiles.Result.NOT_ALLOWED);

        settings.tuga = List.of(StorageTool.READ_FILE);
        connections.connection = null;
        assertThat(files.offerToTuga()).isEmpty();
        assertRefused(files.callForTuga("read_file", Map.of("path", "drafts/plan.md")), AgentFiles.Result.NOT_ALLOWED);
    }

    private static void assertRefused(AgentFiles.Result result, String why) {
        assertThat(result.error()).isTrue();
        assertThat(result.refused()).isEqualTo(why);
        assertThat(result.wrote()).isFalse();
    }

    private static final class Settings implements AgentStorageRepository {
        List<StorageTool> tools = List.of();
        List<StorageTool> tuga = List.of();
        final List<AgentFolder> folders = new ArrayList<>();

        @Override
        public Optional<List<StorageTool>> tools(UUID workspaceId) {
            return Optional.of(tools);
        }

        @Override
        public void saveTools(UUID workspaceId, List<StorageTool> tools, Instant at) {
            this.tools = tools;
        }

        @Override
        public List<StorageTool> tugaTools(UUID workspaceId) {
            return tuga;
        }

        @Override
        public void saveTugaTools(UUID workspaceId, List<StorageTool> tools, Instant at) {
            this.tuga = tools;
        }

        @Override
        public List<AgentFolder> folders(UUID workspaceId) {
            return List.copyOf(folders);
        }

        @Override
        public void saveFolder(UUID workspaceId, AgentFolder folder, Instant at) {
            folders.add(folder);
        }

        @Override
        public boolean deleteFolder(UUID workspaceId, String path) {
            return folders.removeIf(folder -> folder.path().equals(path));
        }
    }

    private static final class Connections implements StorageRepository {
        StorageConnection connection;

        @Override
        public Optional<StorageConnection> find(UUID workspaceId) {
            return Optional.ofNullable(connection);
        }

        @Override
        public Optional<String> secret(UUID workspaceId, UUID connectionId) {
            return Optional.of("s".repeat(40));
        }

        @Override
        public boolean save(StorageConnection connection, String secret, boolean replace) {
            this.connection = connection;
            return true;
        }

        @Override
        public boolean markChecked(UUID workspaceId, UUID connectionId, Instant at) {
            return true;
        }

        @Override
        public boolean delete(UUID workspaceId) {
            connection = null;
            return true;
        }
    }

    /** One store for the bucket and ConXist's own, keyed by object key alone. */
    private static final class Objects implements ObjectStore {
        final Map<String, byte[]> content = new HashMap<>();

        @Override
        public void put(Bucket bucket, String key, byte[] bytes) {
            content.put(key, bytes);
        }

        @Override
        public byte[] get(Bucket bucket, String key) {
            byte[] bytes = content.get(key);
            if (bytes == null) {
                throw new Failure(Failure.Reason.NO_FILE, "No such file.");
            }
            return bytes;
        }

        @Override
        public void delete(Bucket bucket, String key) {
            content.remove(key);
        }

        @Override
        public List<BucketInfo> buckets(Bucket key) {
            return List.of();
        }

        @Override
        public void reach(Bucket bucket) {
        }

        @Override
        public boolean exists(Bucket bucket, String key) {
            return content.containsKey(key);
        }

        @Override
        public Listing list(Bucket bucket, String prefix, String cursor, int max) {
            List<String> folders = new ArrayList<>();
            List<Entry> files = new ArrayList<>();
            content.forEach((key, bytes) -> {
                if (!key.startsWith(prefix)) {
                    return;
                }
                String rest = key.substring(prefix.length());
                int slash = rest.indexOf('/');
                if (slash >= 0) {
                    String folder = prefix + rest.substring(0, slash + 1);
                    if (!folders.contains(folder)) {
                        folders.add(folder);
                    }
                } else {
                    files.add(new Entry(key, bytes.length, NOW));
                }
            });
            return new Listing(folders, files, null);
        }
    }

    private static final class NoLabels implements StoredFileLabels {

        @Override
        public Map<String, ReadingFolder> readingFolders(UUID workspaceId, Collection<String> folders) {
            return Map.of();
        }

        @Override
        public Map<UUID, String> sourceNames(UUID workspaceId, Collection<UUID> sourceIds) {
            return Map.of();
        }

        @Override
        public Map<String, Document> documents(UUID workspaceId, Collection<String> references) {
            return Map.of();
        }
    }
}
