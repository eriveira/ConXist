package com.conxist.connectors.adapter.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import com.conxist.capture.adapter.files.LocalFileStore;
import com.conxist.connectors.application.ObjectStore;
import com.conxist.platform.SecretBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalObjectStoreTest {

    private static final ObjectStore.Bucket ANY = new ObjectStore.Bucket("conxist", "conxist", "", "");
    private final SecretBox box = new SecretBox(new byte[32]);
    private final UUID workspace = UUID.randomUUID();

    @TempDir
    Path root;

    @Test
    void keeps_files_sealed_and_lists_folders_and_files_by_name_a_page_at_a_time() throws Exception {
        LocalObjectStore store = new LocalObjectStore(root, box);
        store.put(ANY, workspace + "/b.md", bytes("bee"));
        store.put(ANY, workspace + "/a.md", bytes("ay"));
        store.put(ANY, workspace + "/contracts/c.md", bytes("see"));

        assertThat(Files.readAllBytes(root.resolve(workspace + "/a.md"))).isNotEqualTo(bytes("ay"));
        assertThat(store.get(ANY, workspace + "/a.md")).isEqualTo(bytes("ay"));

        ObjectStore.Listing first = store.list(ANY, workspace + "/", null, 2);
        assertThat(first.files()).extracting(ObjectStore.Entry::key).containsExactly(workspace + "/a.md", workspace + "/b.md");
        assertThat(first.files().get(0).size()).isEqualTo(2);
        ObjectStore.Listing second = store.list(ANY, workspace + "/", first.next(), 2);
        assertThat(second.folders()).containsExactly(workspace + "/contracts/");
        assertThat(second.next()).isNull();
        assertThat(store.list(ANY, workspace + "/a.md", null, 10).files()).hasSize(1);
        assertThat(store.list(ANY, UUID.randomUUID() + "/", null, 10).files()).isEmpty();
    }

    @Test
    void reads_uploads_kept_before_and_removes_a_folder_with_its_last_file() {
        String key = new LocalFileStore(root, box).store(workspace, UUID.randomUUID(), bytes("old upload"));
        LocalObjectStore store = new LocalObjectStore(root, box);
        assertThat(store.get(ANY, key)).isEqualTo(bytes("old upload"));

        store.delete(ANY, key);
        assertThat(root.resolve(key).getParent()).doesNotExist();
        assertThat(root.resolve(workspace.toString())).exists();
    }

    @Test
    void refuses_keys_that_leave_the_storage_folder() {
        LocalObjectStore store = new LocalObjectStore(root, box);
        for (String key : new String[] {"../x", workspace + "/../../x", "/etc/passwd", ".writing/x", ""}) {
            assertThatThrownBy(() -> store.put(ANY, key, bytes("x"))).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> store.get(ANY, workspace + "/missing.md"))
                .isInstanceOfSatisfying(ObjectStore.Failure.class,
                        failure -> assertThat(failure.reason()).isEqualTo(ObjectStore.Failure.Reason.NO_FILE));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
