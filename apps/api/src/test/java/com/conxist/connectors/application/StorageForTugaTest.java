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
import com.conxist.platform.SecretBox;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tuga's way into the workspace's storage (ADR 0040, ADR 0041), the real gate: only the tools a person switched on for
 * Tuga; reads anywhere in the workspace's own folder but ConXist's own; writes and deletes only as proposals, only in
 * folders a person lets Tuga write in, never a source's, made only when the person presses; nothing once the storage
 * is gone.
 */
class StorageForTugaTest {

    private static final UUID WORKSPACE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

    private final Settings settings = new Settings();
    private final Connections connections = new Connections();
    private final Objects objects = new Objects();
    private final NoLabels labels = new NoLabels();
    private final MovingClock clock = new MovingClock();
    private StorageForAgents files;

    @BeforeEach
    void setUp() {
        StoragePlaces places = new StoragePlaces(connections, objects, objects);
        BrowseStorage browse = new BrowseStorage(places, labels, () -> WORKSPACE, 25L * 1024 * 1024);
        files = new StorageForAgents(new AllowedAgentStorage(settings, connections, labels, () -> WORKSPACE), settings,
                connections, browse, () -> WORKSPACE, new SecretBox(new byte[32]), clock);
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
    void tuga_gets_no_write_tool_and_writes_nothing_until_a_person_lets_it_write_in_a_folder() {
        settings.tuga = List.of(StorageTool.READ_FILE, StorageTool.WRITE_FILE, StorageTool.DELETE_FILE);

        assertThat(files.offerToTuga()).extracting(AgentFiles.Tool::id).containsExactly("read_file");
        assertRefused(files.proposeForTuga("write_file", Map.of("path", "drafts/new.md", "text", "Hi"), WRITES),
                AgentFiles.Result.OUTSIDE_FOLDERS);
        assertRefused(files.applyForTuga(new AgentFiles.Change("delete_file", "drafts/plan.md", null, true, null), WRITES),
                AgentFiles.Result.CHANGE_STALE);
        assertThat(objects.content).containsKey(key("drafts/plan.md")).doesNotContainKey(key("drafts/new.md"));
    }

    @Test
    void tuga_proposes_a_write_without_making_it_and_the_persons_press_makes_it() {
        settings.tuga = List.of(StorageTool.READ_FILE, StorageTool.WRITE_FILE);
        settings.tugaFolders.add("drafts/");

        assertThat(files.offerToTuga()).extracting(AgentFiles.Tool::id).containsExactly("read_file", "write_file");
        AgentFiles.Proposal proposal = files.proposeForTuga("write_file",
                Map.of("path", "drafts/plan.md", "text", "The new plan."), WRITES);
        assertThat(proposal.result().error()).isFalse();
        assertThat(proposal.result().wrote()).isFalse();
        assertThat(proposal.change()).extracting(AgentFiles.Change::tool, AgentFiles.Change::path, AgentFiles.Change::text,
                AgentFiles.Change::replaces).containsExactly("write_file", "drafts/plan.md", "The new plan.", true);
        assertThat(proposal.change().token()).isNotBlank();
        assertThat(new String(objects.content.get(key("drafts/plan.md")), StandardCharsets.UTF_8)).isEqualTo("The plan.");
        assertRefused(files.callForTuga("write_file", Map.of("path", "drafts/plan.md", "text", "x")),
                AgentFiles.Result.NOT_ALLOWED);

        AgentFiles.Result made = files.applyForTuga(proposal.change(), WRITES);

        assertThat(made.error()).isFalse();
        assertThat(made.wrote()).isTrue();
        assertThat(new String(objects.content.get(key("drafts/plan.md")), StandardCharsets.UTF_8)).isEqualTo("The new plan.");
    }

    @Test
    void tuga_proposes_a_delete_only_of_a_file_that_is_there_and_the_press_deletes_it() {
        settings.tuga = List.of(StorageTool.DELETE_FILE);
        settings.tugaFolders.add("drafts/");

        assertThat(files.proposeForTuga("delete_file", Map.of("path", "drafts/gone.md"), WRITES).change()).isNull();
        AgentFiles.Proposal proposal = files.proposeForTuga("delete_file", Map.of("path", "drafts/plan.md"), WRITES);
        assertThat(proposal.change()).extracting(AgentFiles.Change::tool, AgentFiles.Change::path, AgentFiles.Change::text,
                AgentFiles.Change::replaces).containsExactly("delete_file", "drafts/plan.md", null, true);
        assertThat(objects.content).containsKey(key("drafts/plan.md"));

        assertThat(files.applyForTuga(proposal.change(), WRITES).wrote()).isTrue();
        assertThat(objects.content).doesNotContainKey(key("drafts/plan.md"));
    }

    @Test
    void tuga_never_changes_a_file_outside_its_folders_in_a_source_or_in_conxists_own_even_when_the_person_presses() {
        UUID source = UUID.randomUUID();
        labels.sources.add(source);
        settings.folders.add(new AgentFolder(source + "/", true));
        settings.folders.add(new AgentFolder("contracts/", false));
        settings.tugaFolders.addAll(List.of("drafts/", source + "/", "contracts/"));
        settings.tuga = List.of(StorageTool.WRITE_FILE, StorageTool.DELETE_FILE);
        objects.content.put(key(source + "/call.txt"), "Transcript.".getBytes(StandardCharsets.UTF_8));

        assertRefused(files.proposeForTuga("delete_file", Map.of("path", source + "/call.txt"), WRITES),
                AgentFiles.Result.SOURCE_FOLDER);
        assertRefused(files.proposeForTuga("write_file", Map.of("path", "contracts/x.md", "text", "Hi"), WRITES),
                AgentFiles.Result.OUTSIDE_FOLDERS);
        assertRefused(files.proposeForTuga("write_file", Map.of("path", "private/pay.md", "text", "Hi"), WRITES),
                AgentFiles.Result.OUTSIDE_FOLDERS);
        assertThat(files.proposeForTuga("write_file", Map.of("path", ".conxist/memory.md", "text", "Hi"), WRITES).change())
                .isNull();
        assertThat(files.proposeForTuga("write_file", Map.of("path", "drafts/../private/pay.md", "text", "Hi"), WRITES)
                .change()).isNull();
        // A press the browser makes up, or changes, is not one Tuga proposed.
        for (AgentFiles.Change forged : List.of(
                new AgentFiles.Change("delete_file", source + "/call.txt", null, true, null),
                new AgentFiles.Change("write_file", "private/pay.md", "Hi", true, "bm90LWEtc2VhbA"))) {
            assertRefused(files.applyForTuga(forged, WRITES), AgentFiles.Result.CHANGE_STALE);
        }
        assertThat(objects.content).containsKey(key(source + "/call.txt")).doesNotContainKey(key(".conxist/memory.md"));
        assertThat(new String(objects.content.get(key("private/pay.md")), StandardCharsets.UTF_8)).isEqualTo("Salaries.");
    }

    @Test
    void a_folder_agents_may_no_longer_write_to_or_a_switch_turned_off_stops_tugas_press() {
        settings.tuga = List.of(StorageTool.WRITE_FILE);
        settings.tugaFolders.add("drafts/");
        AgentFiles.Change change = files.proposeForTuga("write_file", Map.of("path", "drafts/new.md", "text", "Hi"),
                WRITES).change();
        assertThat(change).isNotNull();

        settings.folders.set(0, new AgentFolder("drafts/", false));
        assertRefused(files.applyForTuga(change, WRITES), AgentFiles.Result.OUTSIDE_FOLDERS);
        assertThat(files.offerToTuga()).isEmpty();

        settings.folders.set(0, new AgentFolder("drafts/", true));
        settings.tuga = List.of();
        assertRefused(files.applyForTuga(change, WRITES), AgentFiles.Result.NOT_ALLOWED);
        assertThat(objects.content).doesNotContainKey(key("drafts/new.md"));
    }

    @Test
    void a_proposal_keeps_to_the_runs_files_and_largest_file() {
        settings.tuga = List.of(StorageTool.WRITE_FILE);
        settings.tugaFolders.add("drafts/");

        assertRefused(files.proposeForTuga("write_file", Map.of("path", "drafts/a.md", "text", "Hi"),
                new AgentFiles.Writes(1024, 0)), AgentFiles.Result.WRITES_USED);
        assertRefused(files.proposeForTuga("write_file", Map.of("path", "drafts/a.md", "text", "x".repeat(11)),
                new AgentFiles.Writes(10, 5)), AgentFiles.Result.FILE_TOO_LARGE);
        AgentFiles.Change fits = files.proposeForTuga("write_file", Map.of("path", "drafts/a.md", "text", "x".repeat(11)),
                new AgentFiles.Writes(20, 1)).change();
        assertRefused(files.applyForTuga(fits, new AgentFiles.Writes(10, 1)), AgentFiles.Result.FILE_TOO_LARGE);
    }

    @Test
    void the_press_makes_only_the_change_tuga_proposed_as_shown_and_only_while_it_is_fresh() {
        settings.tuga = List.of(StorageTool.WRITE_FILE, StorageTool.DELETE_FILE);
        settings.tugaFolders.add("drafts/");
        AgentFiles.Change shown = files.proposeForTuga("write_file", Map.of("path", "drafts/new.md", "text", "Hi"),
                WRITES).change();

        for (AgentFiles.Change altered : List.of(
                new AgentFiles.Change("write_file", "drafts/new.md", "Something else", false, shown.token()),
                new AgentFiles.Change("write_file", "drafts/plan.md", "Hi", true, shown.token()),
                new AgentFiles.Change("delete_file", "drafts/new.md", null, false, shown.token()))) {
            assertRefused(files.applyForTuga(altered, WRITES), AgentFiles.Result.CHANGE_STALE);
        }

        // A file appeared at that path since the card said "New file": nothing is overwritten.
        objects.content.put(key("drafts/new.md"), "Someone's.".getBytes(StandardCharsets.UTF_8));
        assertRefused(files.applyForTuga(shown, WRITES), AgentFiles.Result.CHANGE_STALE);
        objects.content.remove(key("drafts/new.md"));

        clock.now = clock.now.plus(Duration.ofHours(3));
        assertRefused(files.applyForTuga(shown, WRITES), AgentFiles.Result.CHANGE_STALE);
        assertThat(objects.content).doesNotContainKey(key("drafts/new.md"));
    }

    @Test
    void tuga_never_writes_in_a_folder_conxist_reads_for_an_upload_source() {
        settings.tuga = List.of(StorageTool.WRITE_FILE);
        settings.tugaFolders.add("drafts/");
        labels.reading.add("drafts/notes/");

        assertRefused(files.proposeForTuga("write_file", Map.of("path", "drafts/notes/a.md", "text", "Hi"), WRITES),
                AgentFiles.Result.SOURCE_FOLDER);
        assertThat(files.proposeForTuga("write_file", Map.of("path", "drafts/a.md", "text", "Hi"), WRITES).change())
                .isNotNull();

        labels.reading.add("drafts/");
        assertThat(files.offerToTuga()).isEmpty();
        assertRefused(files.proposeForTuga("write_file", Map.of("path", "drafts/a.md", "text", "Hi"), WRITES),
                AgentFiles.Result.SOURCE_FOLDER);
    }

    private static final class MovingClock extends Clock {
        Instant now = NOW;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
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

    private static final AgentFiles.Writes WRITES = new AgentFiles.Writes(1024 * 1024, 20);

    private static String key(String path) {
        return "conxist/" + WORKSPACE + "/" + path;
    }

    private static void assertRefused(AgentFiles.Proposal proposal, String why) {
        assertRefused(proposal.result(), why);
        assertThat(proposal.change()).isNull();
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
        final List<String> tugaFolders = new ArrayList<>();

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

        @Override
        public List<String> tugaWriteFolders(UUID workspaceId) {
            return List.copyOf(tugaFolders);
        }

        @Override
        public boolean setTugaWritable(UUID workspaceId, String path, boolean on) {
            return on ? tugaFolders.add(path) : tugaFolders.remove(path);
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

    /** Labels no file; names the sources in {@code sources}. */
    private static final class NoLabels implements StoredFileLabels {
        final List<UUID> sources = new ArrayList<>();
        final List<String> reading = new ArrayList<>();

        @Override
        public Map<String, ReadingFolder> readingFolders(UUID workspaceId, Collection<String> folders) {
            Map<String, ReadingFolder> found = new HashMap<>();
            folders.stream().filter(reading::contains)
                    .forEach(folder -> found.put(folder, new ReadingFolder(folder, UUID.randomUUID(), "Notes", true)));
            return found;
        }

        @Override
        public Map<UUID, String> sourceNames(UUID workspaceId, Collection<UUID> sourceIds) {
            Map<UUID, String> names = new HashMap<>();
            sourceIds.stream().filter(sources::contains).forEach(id -> names.put(id, "Plaud"));
            return names;
        }

        @Override
        public Map<String, Document> documents(UUID workspaceId, Collection<String> references) {
            return Map.of();
        }
    }
}
