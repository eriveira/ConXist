package com.conxist.connectors.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class StoragePathTest {

    @Test
    void a_folder_ends_with_a_slash_and_the_workspaces_own_folder_is_empty() {
        assertThat(StoragePath.folder("")).isEmpty();
        assertThat(StoragePath.folder(null)).isEmpty();
        assertThat(StoragePath.folder("contracts")).isEqualTo("contracts/");
        assertThat(StoragePath.folder("a/b/")).isEqualTo("a/b/");
    }

    @Test
    void never_steps_outside_the_workspaces_folder() {
        for (String path : new String[] {"..", "../x/", "a/../b/", "/", "/a/", "a//b/", "./", "a\\b/", "a\u0000/"}) {
            assertThatThrownBy(() -> StoragePath.folder(path)).as(path).isInstanceOf(InvalidStorage.class);
        }
        for (String path : new String[] {"", "a/", "../x", "/x", "a/./x"}) {
            assertThatThrownBy(() -> StoragePath.file(path)).as(path).isInstanceOf(InvalidStorage.class);
        }
        assertThatThrownBy(() -> StoragePath.folder("a/".repeat(500))).isInstanceOf(InvalidStorage.class);
    }

    @Test
    void a_name_is_one_segment() {
        assertThat(StoragePath.name(" notes.md ")).isEqualTo("notes.md");
        assertThatThrownBy(() -> StoragePath.name("a/b.md")).isInstanceOf(InvalidStorage.class);
        assertThatThrownBy(() -> StoragePath.name("..")).isInstanceOf(InvalidStorage.class);
        assertThatThrownBy(() -> StoragePath.name("x".repeat(256))).isInstanceOf(InvalidStorage.class);
        // A right-to-left override or a C1 control could make a name read as something else.
        assertThatThrownBy(() -> StoragePath.name("invoice\u202Efdp.exe")).isInstanceOf(InvalidStorage.class);
        assertThatThrownBy(() -> StoragePath.name("a\u0085b")).isInstanceOf(InvalidStorage.class);
    }

    @Test
    void conxists_own_folder_and_check_files_are_reserved() {
        assertThat(StoragePath.reserved(".conxist/memory/a.md")).isTrue();
        assertThat(StoragePath.reserved(".conxist")).isTrue();
        assertThat(StoragePath.reserved("a/.conxist-check-1")).isTrue();
        assertThat(StoragePath.reserved("a/.conxist/b")).isFalse();
        assertThat(StoragePath.reserved("notes/.conxisting.md")).isFalse();
    }
}
