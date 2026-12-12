package com.conxist.connectors.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import com.conxist.connectors.adapter.storage.NioComputerDisk;
import com.conxist.platform.NotFound;
import com.conxist.platform.RuleViolation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** "Choose where to save" on this computer (ADR 0067), on a real folder of the disk. */
class ComputerFoldersTest {

    @TempDir
    Path disk;
    private Path home;
    private Path outside;
    private ComputerFolders computer;

    @BeforeEach
    void setUp() throws Exception {
        home = Files.createDirectories(disk.resolve("home/alex")).toRealPath();
        Files.createDirectories(home.resolve("Documents/Meeting notes"));
        Files.createDirectories(home.resolve("Desktop"));
        Files.createDirectories(home.resolve(".ssh"));
        Files.writeString(home.resolve("Documents/Q4 plan.docx"), "plan");
        Files.writeString(home.resolve("Documents/.DS_Store"), "x");
        outside = Files.createDirectories(disk.resolve("etc")).toRealPath();
        computer = new ComputerFolders(new NioComputerDisk(), List.of(home.toString()), home.toString());
    }

    @Test
    void it_opens_on_the_allowed_folder_with_its_places_and_hides_what_is_hidden() {
        ComputerFolders.FolderView top = computer.folder(null);

        assertThat(top.path()).isEqualTo(home + "/");
        assertThat(top.shown()).isEqualTo("~/");
        assertThat(top.parent()).isNull();
        assertThat(top.places()).extracting(ComputerFolders.Place::label).containsExactly("alex", "Desktop", "Documents");
        assertThat(top.folders()).extracting(ComputerFolders.Entry::name).containsExactly("Desktop", "Documents");

        ComputerFolders.FolderView documents = computer.folder(home + "/Documents");
        assertThat(documents.shown()).isEqualTo("~/Documents/");
        assertThat(documents.parent()).isEqualTo(home + "/");
        assertThat(documents.folders()).extracting(ComputerFolders.Entry::name).containsExactly("Meeting notes");
        assertThat(documents.files()).containsExactly("Q4 plan.docx");
    }

    @Test
    void it_never_reaches_outside_the_allowed_folders_by_path_or_by_link() throws Exception {
        Files.createSymbolicLink(home.resolve("Documents/escape"), outside);

        for (String path : List.of(outside.toString(), home + "/../..", home + "/.ssh", home + "/Documents/escape")) {
            assertThatThrownBy(() -> computer.folder(path)).isInstanceOf(RuleViolation.class);
            assertThat(computer.reachable(path)).isFalse();
        }
        // A link is never listed, and nothing is written through one.
        assertThat(computer.folder(home + "/Documents").folders()).extracting(ComputerFolders.Entry::name)
                .containsExactly("Meeting notes");
        assertThatThrownBy(() -> computer.put(home + "/Documents/escape", "x.md", new byte[0], false))
                .isInstanceOf(RuleViolation.class);
        assertThat(outside.toFile().list()).isEmpty();
    }

    @Test
    void a_new_folder_and_a_saved_file_land_right_where_they_were_chosen() throws Exception {
        ComputerFolders.FolderView made = computer.create(home + "/Documents", "Client answers");
        assertThat(made.path()).isEqualTo(home + "/Documents/Client answers/");
        assertThatThrownBy(() -> computer.create(home + "/Documents", "../up")).isInstanceOf(RuleViolation.class);
        assertThatThrownBy(() -> computer.create(home + "/Documents", ".hidden")).isInstanceOf(RuleViolation.class);
        assertThatThrownBy(() -> computer.create(home + "/Documents", "Client answers"))
                .hasFieldOrPropertyWithValue("code", "storage.computer-name-taken");

        String folder = home + "/Documents/Client answers/";
        assertThat(computer.put(folder, "2026-12-12 Sync.md", "first".getBytes(StandardCharsets.UTF_8), false))
                .isEqualTo("~/Documents/Client answers/2026-12-12 Sync.md");
        assertThat(computer.taken(folder, "2026-12-12 Sync.md")).isTrue();
        assertThat(computer.put(folder, "2026-12-12 Sync.md", "second".getBytes(StandardCharsets.UTF_8), false))
                .isEqualTo("~/Documents/Client answers/2026-12-12 Sync (2).md");
        computer.put(folder, "2026-12-12 Sync.md", "third".getBytes(StandardCharsets.UTF_8), true);
        assertThat(Files.readString(Path.of(folder, "2026-12-12 Sync.md"))).isEqualTo("third");
        assertThatThrownBy(() -> computer.put(folder, "a/b.md", new byte[0], false)).isInstanceOf(RuleViolation.class);
    }

    @Test
    void a_computer_that_allows_no_folder_offers_none() {
        ComputerFolders none = new ComputerFolders(new NioComputerDisk(), List.of(), home.toString());

        assertThat(none.offered()).isFalse();
        assertThatThrownBy(() -> none.folder(null)).isInstanceOf(NotFound.class)
                .hasFieldOrPropertyWithValue("code", "computer.off");
        assertThat(none.reachable(home.toString())).isFalse();
    }
}
