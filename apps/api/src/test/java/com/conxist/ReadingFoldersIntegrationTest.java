package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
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

/** "Agents can read" on folders and files of the workspace's storage (ADR 0038), with a fake Cloudflare R2. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class, WorkspaceHeaderConfiguration.class})
class ReadingFoldersIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    FakeR2Server r2;

    private String folder;
    private String base;

    @BeforeEach
    void workspace() throws Exception {
        WorkspaceHeaderConfiguration.ensure(jdbc);
        jdbc.sql("delete from storage_connections").update();
        r2.clear();
        mvc.perform(put("/api/storage").contentType(MediaType.APPLICATION_JSON).content("""
                {"accountId":"%s","bucket":"%s","folder":"/uploads/","accessKeyId":"%s","secret":"%s"}
                """.formatted(FakeR2Server.ACCOUNT_ID, FakeR2Server.BUCKET, FakeR2Server.ACCESS_KEY_ID, FakeR2Server.SECRET)))
                .andExpect(status().isOk());
        folder = "contracts-" + UUID.randomUUID().toString().substring(0, 6) + "/";
        base = "uploads/" + WorkspaceHeaderConfiguration.TEST_WORKSPACE + "/" + folder;
    }

    @AfterEach
    void clean() {
        jdbc.sql("delete from storage_connections").update();
        r2.clear();
    }

    @Test
    void turning_a_folder_on_reads_its_files_into_one_source_and_off_forgets_the_text_but_keeps_the_files() throws Exception {
        r2.put(base + "terms.md", "# Terms\nPay in 30 days.".getBytes(StandardCharsets.UTF_8));
        r2.put(base + "photo.png", new byte[] {(byte) 0x89, 80, 78, 71});
        r2.put(base + "old/kept.md", "# Not right in it".getBytes(StandardCharsets.UTF_8));

        turn(folder, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.reading").value(true)).andExpect(jsonPath("$.read").value(1))
                .andExpect(jsonPath("$.unreadable").value(1));
        UUID sourceId = jdbc.sql("select source_id from reading_folders where folder = :folder").param("folder", folder)
                .query(UUID.class).single();
        assertThat(documents(sourceId)).isEqualTo(1);
        mvc.perform(get("/api/storage/files"))
                .andExpect(jsonPath("$.folders[?(@.path == '" + folder + "')].reading").value(org.hamcrest.Matchers.contains(true)))
                .andExpect(jsonPath("$.folders[?(@.path == '" + folder + "')].kind").value(org.hamcrest.Matchers.contains("SOURCE")));
        mvc.perform(get("/api/storage/files").param("path", folder))
                .andExpect(jsonPath("$.reading").value(true))
                .andExpect(jsonPath("$.files[?(@.name == 'terms.md')].document.sourceId").value(org.hamcrest.Matchers.contains(sourceId.toString())))
                .andExpect(jsonPath("$.files[?(@.name == 'photo.png')].document").value(org.hamcrest.Matchers.contains(org.hamcrest.Matchers.nullValue())));
        mvc.perform(get("/api/sources/{id}/documents/{doc}", sourceId, documentId(sourceId)))
                .andExpect(jsonPath("$.text").value("# Terms\nPay in 30 days."));

        turn(folder, false).andExpect(status().isOk()).andExpect(jsonPath("$.reading").value(false));
        assertThat(documents(sourceId)).isZero();
        assertThat(r2.objects()).containsKey(FakeR2Server.BUCKET + "/" + base + "terms.md");
        mvc.perform(get("/api/storage/files").param("path", folder)).andExpect(jsonPath("$.reading").value(false));
        mvc.perform(get("/api/storage/reading"))
                .andExpect(jsonPath("$[?(@.folder == '" + folder + "')]").isEmpty());

        turn(folder, true).andExpect(jsonPath("$.read").value(1));
        mvc.perform(get("/api/storage/reading"))
                .andExpect(jsonPath("$[?(@.folder == '" + folder + "')]").isNotEmpty());
        assertThat(jdbc.sql("select count(*) from reading_folders where folder = :folder").param("folder", folder)
                .query(Integer.class).single()).isEqualTo(1);
        assertThat(documents(sourceId)).isEqualTo(1);
    }

    @Test
    void a_file_can_be_turned_off_and_on_alone_and_an_upload_there_is_read_when_turned_on() throws Exception {
        r2.put(base + "terms.md", "# Terms".getBytes(StandardCharsets.UTF_8));
        turn(folder, true).andExpect(status().isOk());
        UUID sourceId = jdbc.sql("select source_id from reading_folders where folder = :folder").param("folder", folder)
                .query(UUID.class).single();

        file(folder + "terms.md", false).andExpect(status().isOk()).andExpect(jsonPath("$.reading").value(false));
        assertThat(documents(sourceId)).isZero();
        turn(folder, true).andExpect(jsonPath("$.read").value(0));
        assertThat(documents(sourceId)).isZero();
        file(folder + "terms.md", true).andExpect(jsonPath("$.reading").value(true))
                .andExpect(jsonPath("$.documentId").isNotEmpty());
        assertThat(documents(sourceId)).isEqualTo(1);

        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "notes.txt", "text/plain",
                        "Notes".getBytes(StandardCharsets.UTF_8))).param("folder", folder))
                .andExpect(status().isCreated());
        file(folder + "notes.txt", true).andExpect(status().isOk());
        assertThat(documents(sourceId)).isEqualTo(2);

        mvc.perform(multipart("/api/storage/files").file(new MockMultipartFile("file", "board.zip", "application/zip",
                        new byte[] {80, 75, 3, 4})).param("folder", folder))
                .andExpect(status().isCreated());
        file(folder + "board.zip", true).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("document.unreadable"));

        mvc.perform(delete("/api/sources/{id}/documents/{doc}", sourceId, documentId(sourceId)))
                .andExpect(status().isNoContent());
        assertThat(r2.objects().keySet()).anyMatch(key -> key.endsWith(folder + "terms.md"))
                .anyMatch(key -> key.endsWith(folder + "notes.txt"));
    }

    @Test
    void refuses_a_file_of_a_folder_that_is_off_the_top_conxists_own_folder_and_paths_outside() throws Exception {
        r2.put(base + "terms.md", "# Terms".getBytes(StandardCharsets.UTF_8));
        file(folder + "terms.md", true).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("reading.folder-off"));
        turn("", true).andExpect(status().isBadRequest());
        turn("/", true).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("reading.top"));
        turn(".conxist/", true).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("storage.reserved"));
        turn("../other/", true).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("storage.path"));
        file("../other/a.md", true).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("storage.path"));
    }

    @Test
    void a_folder_of_more_than_100_files_is_refused() throws Exception {
        for (int i = 0; i <= 100; i++) {
            r2.put(base + "f" + i + ".txt", "x".getBytes(StandardCharsets.UTF_8));
        }
        turn(folder, true).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("reading.too-many-files"));
    }

    @Test
    void an_upload_sources_own_folder_is_read_and_a_folder_sources_files_come_from_the_storage_view() throws Exception {
        String sourceId = JsonMapper.builder().build().readTree(mvc.perform(post("/api/sources").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"UPLOAD\",\"name\":\"Specs " + UUID.randomUUID().toString().substring(0, 6) + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asString();
        mvc.perform(multipart("/api/sources/{id}/files", sourceId).file(new MockMultipartFile("file", "spec.md", "text/markdown",
                        "# Spec".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/storage/files"))
                .andExpect(jsonPath("$.folders[?(@.path == '" + sourceId + "/')].reading").value(org.hamcrest.Matchers.contains(true)));

        r2.put(base + "terms.md", "# Terms".getBytes(StandardCharsets.UTF_8));
        turn(folder, true).andExpect(status().isOk());
        UUID folderSource = jdbc.sql("select source_id from reading_folders where folder = :folder").param("folder", folder)
                .query(UUID.class).single();
        mvc.perform(multipart("/api/sources/{id}/files", folderSource).file(new MockMultipartFile("file", "a.md", "text/markdown",
                        "# A".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("upload.use-storage"));
    }

    private org.springframework.test.web.servlet.ResultActions turn(String path, boolean on) throws Exception {
        return mvc.perform(put("/api/storage/reading").contentType(MediaType.APPLICATION_JSON)
                .content("{\"folder\":\"" + path + "\",\"on\":" + on + "}"));
    }

    private org.springframework.test.web.servlet.ResultActions file(String path, boolean on) throws Exception {
        return mvc.perform(put("/api/storage/reading/file").contentType(MediaType.APPLICATION_JSON)
                .content("{\"path\":\"" + path + "\",\"on\":" + on + "}"));
    }

    private int documents(UUID sourceId) {
        return jdbc.sql("select count(*) from captured_documents where source_id = :id").param("id", sourceId)
                .query(Integer.class).single();
    }

    private UUID documentId(UUID sourceId) {
        return jdbc.sql("select id from captured_documents where source_id = :id order by captured_at limit 1")
                .param("id", sourceId).query(UUID.class).single();
    }
}
