package com.conxist.connectors.adapter.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import com.conxist.connectors.application.ObjectStore;
import org.junit.jupiter.api.Test;

class R2ListingTest {

    @Test
    void reads_folders_files_and_the_next_page() {
        ObjectStore.Listing listing = R2ObjectStore.listing("""
                <?xml version="1.0" encoding="UTF-8"?>
                <ListBucketResult><IsTruncated>true</IsTruncated><NextContinuationToken>t2</NextContinuationToken>
                <Contents><Key>u/w/a.md</Key><LastModified>2026-11-29T10:00:00.000Z</LastModified><Size>12</Size></Contents>
                <CommonPrefixes><Prefix>u/w/s/</Prefix></CommonPrefixes></ListBucketResult>
                """.strip().getBytes(StandardCharsets.UTF_8));

        assertThat(listing.folders()).containsExactly("u/w/s/");
        assertThat(listing.files()).containsExactly(new ObjectStore.Entry("u/w/a.md", 12, Instant.parse("2026-11-29T10:00:00Z")));
        assertThat(listing.next()).isEqualTo("t2");
    }

    @Test
    void refuses_a_doctype_and_a_list_it_cannot_read() {
        String entity = """
                <?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]>
                <ListBucketResult><Contents><Key>&e;</Key></Contents></ListBucketResult>""";
        assertThatThrownBy(() -> R2ObjectStore.listing(entity.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ObjectStore.Failure.class);
        assertThatThrownBy(() -> R2ObjectStore.listing(
                "<ListBucketResult><Contents><Key>a</Key><Size>big</Size></Contents></ListBucketResult>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ObjectStore.Failure.class);
    }
}
