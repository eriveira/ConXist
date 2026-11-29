package com.conxist.connectors.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class BrowseStoragePreviewTest {

    @Test
    void a_cut_drops_only_the_character_it_split() {
        byte[] text = "añb€".getBytes(StandardCharsets.UTF_8); // a, ñ (2 bytes), b, € (3 bytes)
        assertThat(BrowseStorage.whole(Arrays.copyOf(text, 2))).isEqualTo("a".getBytes(StandardCharsets.UTF_8));
        assertThat(BrowseStorage.whole(Arrays.copyOf(text, 3))).isEqualTo("añ".getBytes(StandardCharsets.UTF_8));
        assertThat(BrowseStorage.whole(Arrays.copyOf(text, 6))).isEqualTo("añb".getBytes(StandardCharsets.UTF_8));
        assertThat(BrowseStorage.whole(text)).isEqualTo(text);
    }
}
