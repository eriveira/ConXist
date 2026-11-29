package com.conxist.connectors.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StorageConnectionTest {

    private static final String ACCOUNT = "0123456789ABCDEF0123456789abcdef";
    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    @Test
    void tidies_the_folder_and_keeps_only_the_secrets_last_four_characters() {
        StorageConnection connection = r2("acme-conxist", " /team/uploads// ", "secret-0123456789abcdefc204 ");

        assertThat(connection.folder()).isEqualTo("team/uploads/");
        assertThat(connection.place()).isEqualTo("acme-conxist/team/uploads/");
        assertThat(connection.objectKey("w/s/f")).isEqualTo("team/uploads/w/s/f");
        assertThat(connection.accountId()).isEqualTo(ACCOUNT.toLowerCase());
        assertThat(connection.secretEnding()).isEqualTo("c204");
        assertThat(connection.toString()).doesNotContain("secret-0123456789");
        assertThat(r2("acme-conxist", "", "secret-0123456789abcdefc204").objectKey("w/s/f")).isEqualTo("w/s/f");
    }

    @Test
    void refuses_a_folder_that_climbs_out_and_names_r2_would_refuse() {
        assertCode(() -> r2("acme-conxist", "uploads/../other", "secret-0123456789abcdefc204"), "storage.folder");
        assertCode(() -> r2("acme-conxist", "up loads", "secret-0123456789abcdefc204"), "storage.folder");
        assertCode(() -> r2("Acme_Conxist", "", "secret-0123456789abcdefc204"), "storage.bucket");
        assertCode(() -> r2("acme-conxist", "", "short"), "storage.secret");
        assertCode(() -> StorageConnection.r2(UUID.randomUUID(), UUID.randomUUID(), "acme.evil.test", "acme-conxist",
                "", "fakeR2AccessKeyId0001", "secret-0123456789abcdefc204", NOW), "storage.account");
    }

    private static StorageConnection r2(String bucket, String folder, String secret) {
        return StorageConnection.r2(UUID.randomUUID(), UUID.randomUUID(), ACCOUNT, bucket, folder,
                "fakeR2AccessKeyId0001", secret, NOW);
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(InvalidStorage.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }
}
