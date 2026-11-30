package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.conxist.connectors.WorkspaceStorage;
import com.conxist.connectors.application.StorageRepository;
import com.conxist.connectors.domain.StorageConnection;
import com.conxist.testing.FakePlaudConfiguration;
import com.conxist.testing.FakeR2Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** A workspace's storage (ADR 0033) against a real PostgreSQL and a fake Cloudflare R2 that checks signatures. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class, WorkspaceHeaderConfiguration.class})
class StorageIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    FakeR2Server r2;

    @Autowired
    WorkspaceStorage storage;

    @Autowired
    StorageRepository connections;

    @BeforeEach
    void workspace() {
        WorkspaceHeaderConfiguration.ensure(jdbc);
        jdbc.sql("delete from storage_connections").update();
    }

    @AfterEach
    void clean() {
        jdbc.sql("delete from storage_connections").update();
    }

    @Test
    void connects_r2_only_after_writing_reading_and_removing_a_file_and_never_shows_the_secret() throws Exception {
        mvc.perform(get("/api/storage")).andExpect(status().isNoContent());
        mvc.perform(post("/api/storage/check").contentType(MediaType.APPLICATION_JSON)
                        .content(form(FakeR2Server.BUCKET, "wrong-secret-0123456789abcdef", false)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("storage.r2-bad-key"));
        mvc.perform(post("/api/storage/check").contentType(MediaType.APPLICATION_JSON)
                        .content(form("no-such-bucket", FakeR2Server.SECRET, false)))
                .andExpect(jsonPath("$.code").value("storage.r2-no-bucket"));
        mvc.perform(post("/api/storage/check").contentType(MediaType.APPLICATION_JSON)
                        .content(form("Bad_Bucket", FakeR2Server.SECRET, false)))
                .andExpect(jsonPath("$.code").value("storage.bucket"));

        String saved = mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON)
                        .content(form(FakeR2Server.BUCKET, FakeR2Server.SECRET, false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.place").value("acme-conxist/uploads/"))
                .andExpect(jsonPath("$.keyEnding").value("c204"))
                .andExpect(jsonPath("$.accessKeyEnding").isString())
                .andExpect(jsonPath("$.accessKeyId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(saved).doesNotContain(FakeR2Server.SECRET);
        assertThat(r2.objects().keySet()).noneMatch(key -> key.contains(".conxist-check-"));
        byte[] sealed = jdbc.sql("select secret_sealed from storage_connections").query(byte[].class).single();
        assertThat(new String(sealed, StandardCharsets.ISO_8859_1)).doesNotContain(FakeR2Server.SECRET);

        mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON)
                        .content(form(FakeR2Server.BUCKET, FakeR2Server.SECRET, false)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("storage.exists"));
        mvc.perform(post("/api/storage/test")).andExpect(status().isOk());
    }

    @Test
    void a_key_is_checked_first_then_lists_its_buckets_or_reaches_the_one_it_was_made_for() throws Exception {
        java.util.Set<String> before = r2.objects().keySet();
        // A key that sees every bucket lists them, so the person picks one.
        mvc.perform(post("/api/storage/r2/buckets").contentType(MediaType.APPLICATION_JSON)
                        .content(key(FakeR2Server.ACCESS_KEY_ID, FakeR2Server.SECRET, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.listed").value(true))
                .andExpect(jsonPath("$.buckets[*].name").value(org.hamcrest.Matchers.containsInAnyOrder(
                        FakeR2Server.BUCKET, FakeR2Server.ARCHIVE)));
        // A key Cloudflare doesn't know is refused before any bucket is named.
        mvc.perform(post("/api/storage/r2/buckets").contentType(MediaType.APPLICATION_JSON)
                        .content(key(FakeR2Server.ACCESS_KEY_ID, "wrong-secret-0123456789abcdef", null)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("storage.r2-bad-key"));
        mvc.perform(post("/api/storage/r2/buckets").contentType(MediaType.APPLICATION_JSON)
                        .content(key("someone@example.test", FakeR2Server.SECRET, null).replace(FakeR2Server.ACCOUNT_ID,
                                "someone@example.test")))
                .andExpect(jsonPath("$.code").value("storage.account"));

        // A key made for one bucket can't list; the person types the bucket's name and ConXist checks it.
        mvc.perform(post("/api/storage/r2/buckets").contentType(MediaType.APPLICATION_JSON)
                        .content(key(FakeR2Server.ONE_BUCKET_KEY_ID, FakeR2Server.ONE_BUCKET_SECRET, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.listed").value(false))
                .andExpect(jsonPath("$.buckets").isEmpty());
        mvc.perform(post("/api/storage/r2/bucket").contentType(MediaType.APPLICATION_JSON)
                        .content(key(FakeR2Server.ONE_BUCKET_KEY_ID, FakeR2Server.ONE_BUCKET_SECRET, FakeR2Server.BUCKET)))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/storage/r2/bucket").contentType(MediaType.APPLICATION_JSON)
                        .content(key(FakeR2Server.ONE_BUCKET_KEY_ID, FakeR2Server.ONE_BUCKET_SECRET, FakeR2Server.ARCHIVE)))
                .andExpect(jsonPath("$.code").value("storage.r2-denied"));
        mvc.perform(post("/api/storage/r2/bucket").contentType(MediaType.APPLICATION_JSON)
                        .content(key(FakeR2Server.ACCESS_KEY_ID, FakeR2Server.SECRET, "no-such-bucket")))
                .andExpect(jsonPath("$.code").value("storage.r2-no-bucket"));
        assertThat(r2.objects().keySet()).as("checking a key writes nothing").isEqualTo(before);
    }

    @Test
    void an_upload_goes_to_the_connected_bucket_and_deleting_it_removes_it_there() throws Exception {
        mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON)
                .content(form(FakeR2Server.BUCKET, FakeR2Server.SECRET, false))).andExpect(status().isOk());
        String sourceId = addSource("Specs in R2");
        byte[] content = "# Kickoff\nKept in the workspace's own bucket.".getBytes(StandardCharsets.UTF_8);

        String document = mvc.perform(multipart("/api/sources/{id}/files", sourceId)
                        .file(new MockMultipartFile("file", "notes.md", "text/markdown", content)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String documentId = JsonMapper.builder().build().readTree(document).get("id").asString();

        String prefix = FakeR2Server.BUCKET + "/uploads/" + WorkspaceHeaderConfiguration.TEST_WORKSPACE + "/" + sourceId + "/";
        assertThat(r2.objects()).hasEntrySatisfying(only(prefix), stored -> assertThat(stored).isEqualTo(content));
        assertThat(jdbc.sql("select origin_reference from captured_documents where id = :id")
                .param("id", UUID.fromString(documentId)).query(String.class).single()).startsWith("r2:");

        mvc.perform(delete("/api/sources/{id}/documents/{doc}", sourceId, documentId)).andExpect(status().isNoContent());
        assertThat(r2.objects().keySet()).noneMatch(key -> key.startsWith(prefix));
    }

    @Test
    void switching_storage_asks_first_and_disconnecting_keeps_uploads_in_conxist_again() throws Exception {
        mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON)
                .content(form(FakeR2Server.BUCKET, FakeR2Server.SECRET, false))).andExpect(status().isOk());
        mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON)
                        .content(form(FakeR2Server.BUCKET, FakeR2Server.SECRET, true).replace("uploads", "kept/files")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.place").value("acme-conxist/kept/files/"));
        assertThat(jdbc.sql("select count(*) from storage_connections").query(Integer.class).single()).isOne();

        mvc.perform(delete("/api/storage")).andExpect(status().isNoContent());
        mvc.perform(get("/api/storage")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/storage")).andExpect(status().isNotFound());
        String sourceId = addSource("Specs in ConXist");
        mvc.perform(multipart("/api/sources/{id}/files", sourceId).file(new MockMultipartFile("file", "a.md",
                "text/markdown", "# Here".getBytes(StandardCharsets.UTF_8)))).andExpect(status().isCreated());
        assertThat(jdbc.sql("select origin_reference from captured_documents where source_id = :id")
                .param("id", UUID.fromString(sourceId)).query(String.class).single()).doesNotStartWith("r2:");
    }

    @Test
    void a_reference_reaches_only_its_own_workspaces_bucket() {
        UUID mine = WorkspaceHeaderConfiguration.TEST_WORKSPACE;
        UUID theirs = UUID.randomUUID();
        StorageConnection myConnection = connect(mine, "mine");
        StorageConnection theirConnection = connect(theirs, "theirs");
        String theirPath = theirs + "/" + UUID.randomUUID() + "/" + UUID.randomUUID();
        String theirReference = storage.put(theirs, theirPath, "theirs".getBytes(StandardCharsets.UTF_8)).orElseThrow();
        String theirKey = FakeR2Server.BUCKET + "/theirs/" + theirPath;

        // My connection with their path, and their connection with my path: neither reaches their file.
        assertThatThrownBy(() -> storage.delete("r2:" + myConnection.id() + ":" + theirPath))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> storage.delete("r2:" + theirConnection.id() + ":" + mine + "/" + theirPath.substring(37)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> storage.put(mine, theirPath, new byte[1])).isInstanceOf(IllegalArgumentException.class);
        storage.removal(mine, List.of(theirReference)).run();
        assertThat(r2.objects()).containsKey(theirKey);

        storage.delete(theirReference);
        assertThat(r2.objects()).doesNotContainKey(theirKey);
        connections.delete(theirs);
    }

    @Test
    void a_file_left_in_an_earlier_bucket_stays_there_when_its_document_is_deleted() throws Exception {
        mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON)
                .content(form(FakeR2Server.BUCKET, FakeR2Server.SECRET, false))).andExpect(status().isOk());
        String sourceId = addSource("Before the switch");
        String document = mvc.perform(multipart("/api/sources/{id}/files", sourceId)
                        .file(new MockMultipartFile("file", "a.md", "text/markdown", "# Old".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String documentId = JsonMapper.builder().build().readTree(document).get("id").asString();
        String prefix = FakeR2Server.BUCKET + "/uploads/" + WorkspaceHeaderConfiguration.TEST_WORKSPACE + "/" + sourceId + "/";
        mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON)
                        .content(form(FakeR2Server.BUCKET, FakeR2Server.SECRET, true).replace("uploads", "newer")))
                .andExpect(status().isOk());

        mvc.perform(delete("/api/sources/{id}/documents/{doc}", sourceId, documentId)).andExpect(status().isNoContent());
        assertThat(r2.objects().keySet()).anyMatch(key -> key.startsWith(prefix));
    }

    @Test
    void deleting_a_workspace_removes_the_files_it_put_in_its_bucket_and_its_storage() throws Exception {
        String workspace = JsonMapper.builder().build().readTree(mvc.perform(post("/api/workspaces")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"R2 pilot " + UUID.randomUUID().toString().substring(0, 6) + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asString();
        String name = jdbc.sql("select name from workspaces where id = :id").param("id", UUID.fromString(workspace))
                .query(String.class).single();
        mvc.perform(put("/api/storage").header("X-Workspace-Id", workspace).contentType(MediaType.APPLICATION_JSON)
                .content(form(FakeR2Server.BUCKET, FakeR2Server.SECRET, false))).andExpect(status().isOk());
        String source = JsonMapper.builder().build().readTree(mvc.perform(post("/api/sources").header("X-Workspace-Id", workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"provider\":\"UPLOAD\",\"name\":\"Specs\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asString();
        mvc.perform(multipart("/api/sources/{id}/files", source).header("X-Workspace-Id", workspace)
                .file(new MockMultipartFile("file", "a.md", "text/markdown", "# Gone".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated());
        String prefix = FakeR2Server.BUCKET + "/uploads/" + workspace + "/";
        assertThat(r2.objects().keySet()).anyMatch(key -> key.startsWith(prefix));

        mvc.perform(delete("/api/workspaces/{id}", workspace).contentType(MediaType.APPLICATION_JSON)
                .content(JsonMapper.builder().build().writeValueAsString(Map.of("name", name)))).andExpect(status().isNoContent());

        assertThat(r2.objects().keySet()).noneMatch(key -> key.startsWith(prefix));
        assertThat(jdbc.sql("select count(*) from storage_connections where workspace_id = :id")
                .param("id", UUID.fromString(workspace)).query(Integer.class).single()).isZero();
    }

    @Test
    void an_upload_r2_refuses_says_so_and_keeps_nothing() throws Exception {
        StorageConnection broken = StorageConnection.r2(UUID.randomUUID(), WorkspaceHeaderConfiguration.TEST_WORKSPACE,
                FakeR2Server.ACCOUNT_ID, FakeR2Server.BUCKET, "uploads", FakeR2Server.ACCESS_KEY_ID,
                "revoked-secret-0123456789abcdef", Instant.now());
        connections.save(broken, "revoked-secret-0123456789abcdef", true);
        String sourceId = addSource("Refused");

        mvc.perform(multipart("/api/sources/{id}/files", sourceId).file(new MockMultipartFile("file", "a.md",
                        "text/markdown", "# Refused".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("storage.put-failed"));
        assertThat(jdbc.sql("select count(*) from captured_documents where source_id = :id")
                .param("id", UUID.fromString(sourceId)).query(Integer.class).single()).isZero();
    }

    private StorageConnection connect(UUID workspaceId, String folder) {
        StorageConnection connection = StorageConnection.r2(UUID.randomUUID(), workspaceId, FakeR2Server.ACCOUNT_ID,
                FakeR2Server.BUCKET, folder, FakeR2Server.ACCESS_KEY_ID, FakeR2Server.SECRET, Instant.now());
        assertThat(connections.save(connection, FakeR2Server.SECRET, true)).isTrue();
        return connection;
    }

    private String only(String prefix) {
        return r2.objects().keySet().stream().filter(key -> key.startsWith(prefix)).findFirst().orElse(prefix + "missing");
    }

    private String addSource(String name) throws Exception {
        String body = mvc.perform(post("/api/sources").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"UPLOAD\",\"name\":\"" + name + " " + UUID.randomUUID().toString().substring(0, 6) + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(body).get("id").asString();
    }

    private static String key(String keyId, String secret, String bucket) {
        return """
                {"accountId":"%s","accessKeyId":"%s","secret":"%s","bucket":%s}
                """.formatted(FakeR2Server.ACCOUNT_ID, keyId, secret, bucket == null ? "null" : "\"" + bucket + "\"");
    }

    private static String form(String bucket, String secret, boolean replace) {
        return """
                {"accountId":"%s","bucket":"%s","folder":"/uploads/","accessKeyId":"%s","secret":"%s","replace":%s}
                """.formatted(FakeR2Server.ACCOUNT_ID, bucket, FakeR2Server.ACCESS_KEY_ID, secret, replace);
    }
}
