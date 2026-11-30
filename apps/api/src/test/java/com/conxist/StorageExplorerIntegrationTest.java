package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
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

/** The storage explorer (ADR 0036) against a real PostgreSQL and a fake Cloudflare R2 that checks signatures. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class, WorkspaceHeaderConfiguration.class})
class StorageExplorerIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    FakeR2Server r2;

    @BeforeEach
    void workspace() {
        WorkspaceHeaderConfiguration.ensure(jdbc);
        jdbc.sql("delete from storage_connections").update();
        r2.clear();
    }

    @AfterEach
    void clean() {
        jdbc.sql("delete from storage_connections").update();
        r2.clear();
    }

    @Test
    void lists_the_workspaces_folder_names_source_folders_and_links_uploads_to_their_documents() throws Exception {
        connect();
        String sourceId = addSource("Q3 planning");
        String document = mvc.perform(multipart("/api/sources/{id}/files", sourceId)
                        .file(new MockMultipartFile("file", "roadmap.md", "text/markdown", "# Roadmap".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String documentId = JsonMapper.builder().build().readTree(document).get("id").asString();
        UUID mine = WorkspaceHeaderConfiguration.TEST_WORKSPACE;
        r2.put("uploads/" + mine + "/contracts/vendor.pdf", "pdf".getBytes(StandardCharsets.UTF_8));
        r2.put("uploads/" + mine + "/brand.pdf", "pdf".getBytes(StandardCharsets.UTF_8));
        r2.put("uploads/" + mine + "/.conxist/memory/a.md", "m".getBytes(StandardCharsets.UTF_8));
        r2.put("uploads/" + mine + "/.conxist-check-123", "c".getBytes(StandardCharsets.UTF_8));
        r2.put("uploads/" + UUID.randomUUID() + "/theirs.pdf", "theirs".getBytes(StandardCharsets.UTF_8));

        mvc.perform(get("/api/storage/files"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.place").value("acme-conxist/uploads/"))
                .andExpect(jsonPath("$.writable").value(true))
                .andExpect(jsonPath("$.folders.length()").value(3))
                .andExpect(jsonPath("$.folders[?(@.path == '.conxist/')].kind").value("CONXIST"))
                .andExpect(jsonPath("$.folders[?(@.path == 'contracts/')].kind").value("OWN"))
                .andExpect(jsonPath("$.folders[?(@.path == '" + sourceId + "/')].label").value(org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.startsWith("Q3 planning"))))
                .andExpect(jsonPath("$.files.length()").value(1))
                .andExpect(jsonPath("$.files[0].name").value("brand.pdf"))
                .andExpect(jsonPath("$.files[0].document").doesNotExist());

        mvc.perform(get("/api/storage/files").param("path", sourceId + "/"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source.sourceId").value(sourceId))
                .andExpect(jsonPath("$.files.length()").value(1))
                .andExpect(jsonPath("$.files[0].document.documentId").value(documentId))
                .andExpect(jsonPath("$.files[0].document.title").value("roadmap.md"));
        mvc.perform(get("/api/storage/files").param("path", ".conxist/")).andExpect(jsonPath("$.writable").value(false));
    }

    @Test
    void never_reaches_outside_the_workspaces_folder() throws Exception {
        connect();
        r2.put("uploads/other/secret.txt", "secret".getBytes(StandardCharsets.UTF_8));
        for (String path : List.of("../other/", "/", "a//b/", "./", "a\\b/")) {
            mvc.perform(get("/api/storage/files").param("path", path))
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("storage.path"));
        }
        mvc.perform(get("/api/storage/files/download").param("path", "../other/secret.txt"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "x.txt", "text/plain", new byte[] {1}))
                        .param("folder", "../other/"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void puts_a_file_as_it_is_asks_about_a_name_there_already_and_keeps_both_when_told() throws Exception {
        connect();
        byte[] zip = {80, 75, 3, 4, 0};
        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "board.zip", "application/zip", zip))
                        .param("folder", "contracts/"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.path").value("contracts/board.zip"));
        String key = FakeR2Server.BUCKET + "/uploads/" + WorkspaceHeaderConfiguration.TEST_WORKSPACE + "/contracts/board.zip";
        assertThat(r2.objects().get(key)).isEqualTo(zip);

        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "board.zip", "application/zip", zip))
                        .param("folder", "contracts/"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("storage.file-exists"));
        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "board.zip", "application/zip", zip))
                        .param("folder", "contracts/").param("ifExists", "keep-both"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("board (2).zip"));
        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "board.zip", "application/zip", new byte[] {9}))
                        .param("folder", "contracts/").param("ifExists", "replace"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.name").value("board.zip"));
        assertThat(r2.objects().get(key)).isEqualTo(new byte[] {9});
        assertThat(jdbc.sql("select count(*) from captured_documents where origin_reference like '%board%'")
                .query(Integer.class).single()).isZero();
    }

    @Test
    void conxists_own_folder_is_never_written_from_the_explorer() throws Exception {
        connect();
        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "a.md", "text/markdown", new byte[] {1}))
                        .param("folder", ".conxist/memory/"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("storage.reserved"));
        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", ".conxist-check-1", "text/plain", new byte[] {1})))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("storage.reserved"));
    }

    @Test
    void shows_a_text_files_text_cut_at_200_kb_downloads_any_file_and_refuses_a_preview_of_others() throws Exception {
        connect();
        String base = "uploads/" + WorkspaceHeaderConfiguration.TEST_WORKSPACE + "/";
        r2.put(base + "notes.md", "# Retro\nSee https://example.com".getBytes(StandardCharsets.UTF_8));
        r2.put(base + "big.txt", "a".repeat(250 * 1024).getBytes(StandardCharsets.UTF_8));
        r2.put(base + "photo.png", new byte[] {(byte) 0x89, 80, 78, 71});

        mvc.perform(get("/api/storage/files/text").param("path", "notes.md"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("# Retro\nSee https://example.com"))
                .andExpect(jsonPath("$.cut").value(false));
        mvc.perform(get("/api/storage/files/text").param("path", "big.txt"))
                .andExpect(jsonPath("$.cut").value(true)).andExpect(jsonPath("$.text", org.hamcrest.Matchers.hasLength(200 * 1024)));
        mvc.perform(get("/api/storage/files/text").param("path", "photo.png"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("storage.no-preview"));
        mvc.perform(get("/api/storage/files/download").param("path", "photo.png"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes(new byte[] {(byte) 0x89, 80, 78, 71}));
        mvc.perform(get("/api/storage/files/download").param("path", "gone.pdf"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("storage.file-not-found"));
    }

    @Test
    void a_sources_own_file_is_never_replaced_from_the_explorer() throws Exception {
        connect();
        String sourceId = addSource("Kept");
        mvc.perform(multipart("/api/sources/{id}/files", sourceId)
                .file(new MockMultipartFile("file", "a.md", "text/markdown", "# Kept".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated());
        String held = r2.objects().keySet().stream().filter(key -> key.contains(sourceId + "/")).findFirst().orElseThrow();
        String name = held.substring(held.lastIndexOf('/') + 1);
        byte[] original = r2.objects().get(held);

        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", name, "text/plain", new byte[] {6}))
                        .param("folder", sourceId + "/").param("ifExists", "replace"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("storage.source-file"));
        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", name, "text/plain", new byte[] {6}))
                        .param("folder", sourceId + "/"))
                .andExpect(status().isConflict());
        assertThat(r2.objects().get(held)).isEqualTo(original);
    }

    @Test
    void two_workspaces_sharing_a_bucket_and_folder_never_see_or_touch_each_others_files() throws Exception {
        connect();
        String other = JsonMapper.builder().build().readTree(mvc.perform(post("/api/workspaces")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Other " + UUID.randomUUID().toString().substring(0, 6) + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asString();
        mvc.perform(put("/api/storage").header("X-Workspace-Id", other).contentType(MediaType.APPLICATION_JSON).content(form()))
                .andExpect(status().isOk());
        String sourceId = addSource("Mine");
        mvc.perform(multipart("/api/sources/{id}/files", sourceId)
                .file(new MockMultipartFile("file", "mine.md", "text/markdown", "# Mine".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated());
        r2.put("uploads/" + WorkspaceHeaderConfiguration.TEST_WORKSPACE + "/mine.txt", "mine".getBytes(StandardCharsets.UTF_8));

        mvc.perform(get("/api/storage/files").header("X-Workspace-Id", other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.folders.length()").value(0)).andExpect(jsonPath("$.files.length()").value(0));
        mvc.perform(get("/api/storage/files").header("X-Workspace-Id", other).param("path", sourceId + "/"))
                .andExpect(jsonPath("$.files.length()").value(0)).andExpect(jsonPath("$.source").doesNotExist());
        mvc.perform(get("/api/storage/files/download").header("X-Workspace-Id", other).param("path", "mine.txt"))
                .andExpect(status().isNotFound());
        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "mine.txt", "text/plain", new byte[] {7}))
                        .header("X-Workspace-Id", other).param("ifExists", "replace"))
                .andExpect(status().isCreated());
        assertThat(r2.objects().get(FakeR2Server.BUCKET + "/uploads/" + WorkspaceHeaderConfiguration.TEST_WORKSPACE + "/mine.txt"))
                .isEqualTo("mine".getBytes(StandardCharsets.UTF_8));
        jdbc.sql("delete from storage_connections where workspace_id = :id").param("id", UUID.fromString(other)).update();
    }

    @Test
    void without_a_bucket_the_workspace_browses_uploads_and_reads_folders_in_conxists_own_storage() throws Exception {
        String sourceId = addSource("Kept here");
        mvc.perform(multipart("/api/sources/{id}/files", sourceId)
                .file(new MockMultipartFile("file", "plan.md", "text/markdown", "# Plan".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated());
        String folder = "contracts-" + UUID.randomUUID().toString().substring(0, 6) + "/";

        mvc.perform(get("/api/storage/files")).andExpect(status().isOk())
                .andExpect(jsonPath("$.place").value("ConXist"))
                .andExpect(jsonPath("$.folders[?(@.path == '" + sourceId + "/')].kind").value(org.hamcrest.Matchers.contains("SOURCE")));
        mvc.perform(get("/api/storage/files").param("path", sourceId + "/"))
                .andExpect(jsonPath("$.files.length()").value(1))
                .andExpect(jsonPath("$.files[0].document.title").value("plan.md"));

        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "terms.md", "text/markdown",
                        "# Terms\nPay in 30 days.".getBytes(StandardCharsets.UTF_8))).param("folder", folder))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.path").value(folder + "terms.md"));
        mvc.perform(get("/api/storage/files").param("path", folder))
                .andExpect(jsonPath("$.files.length()").value(1))
                .andExpect(jsonPath("$.files[0].size").value(23))
                .andExpect(jsonPath("$.reading").value(false));
        mvc.perform(get("/api/storage/files/text").param("path", folder + "terms.md"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.text").value("# Terms\nPay in 30 days."));
        mvc.perform(get("/api/storage/files/download").param("path", folder + "terms.md"))
                .andExpect(status().isOk()).andExpect(content().bytes("# Terms\nPay in 30 days.".getBytes(StandardCharsets.UTF_8)));

        mvc.perform(put("/api/storage/reading").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"folder\":\"" + folder + "\",\"on\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.read").value(1));
        mvc.perform(get("/api/storage/files").param("path", folder))
                .andExpect(jsonPath("$.reading").value(true))
                .andExpect(jsonPath("$.files[0].document").exists());

        String other = JsonMapper.builder().build().readTree(mvc.perform(post("/api/workspaces")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Other " + UUID.randomUUID().toString().substring(0, 6) + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asString();
        mvc.perform(get("/api/storage/files").header("X-Workspace-Id", other).param("path", folder))
                .andExpect(status().isOk()).andExpect(jsonPath("$.files.length()").value(0));
        mvc.perform(get("/api/storage/files/download").header("X-Workspace-Id", other).param("path", folder + "terms.md"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/storage/files").param("path", "../")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/storage/files/download").param("path", "../" + other + "/x")).andExpect(status().isUnprocessableContent());
    }

    private void connect() throws Exception {
        mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON)
                .content(form())).andExpect(status().isOk());
    }

    private String addSource(String name) throws Exception {
        String body = mvc.perform(post("/api/sources").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"UPLOAD\",\"name\":\"" + name + " " + UUID.randomUUID().toString().substring(0, 6) + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(body).get("id").asString();
    }

    private static String form() {
        return """
                {"accountId":"%s","bucket":"%s","folder":"/uploads/","accessKeyId":"%s","secret":"%s"}
                """.formatted(FakeR2Server.ACCOUNT_ID, FakeR2Server.BUCKET, FakeR2Server.ACCESS_KEY_ID, FakeR2Server.SECRET);
    }
}
