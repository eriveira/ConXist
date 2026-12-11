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
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import com.conxist.connectors.AgentFiles;
import com.conxist.connectors.application.BrowseStorage;
import com.conxist.platform.RuleViolation;
import com.conxist.testing.FakePlaudConfiguration;
import com.conxist.testing.FakeR2Server;
import com.conxist.testing.TestPersonConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The workspace's storage as an agent's tool (ADR 0037), against a real PostgreSQL and a fake Cloudflare R2: what the
 * workspace allows, what an agent picks, and every call kept inside the agent's folders.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class AgentStorageIntegrationTest {

    private static final String HEADER = WorkspaceHeaderConfiguration.HEADER;
    private static final long MB = 1024 * 1024;

    @Autowired
    MockMvc mvc;

    @Autowired
    FakeR2Server r2;

    @Autowired
    AgentFiles files;

    @Autowired
    BrowseStorage browse;

    @AfterEach
    void clean() {
        r2.clear();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void the_workspace_allows_reading_tools_and_no_folder_until_a_person_adds_one() throws Exception {
        String workspace = workspaceWithStorage("Defaults");
        String sourceId = addSource(workspace, "Q3 planning");

        mvc.perform(get("/api/storage/agents").header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools[?(@.tool == 'list_files')].allowed").value(true))
                .andExpect(jsonPath("$.tools[?(@.tool == 'read_file')].allowed").value(true))
                .andExpect(jsonPath("$.tools[?(@.tool == 'write_file')].allowed").value(false))
                .andExpect(jsonPath("$.tools[?(@.tool == 'write_file')].changesThings").value(true))
                .andExpect(jsonPath("$.folders").isEmpty());

        folder(workspace, sourceId + "/", true)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("storage.source-read-only"));
        folder(workspace, ".conxist/", false).andExpect(jsonPath("$.code").value("storage.agent-folder"));
        folder(workspace, "../other/", false).andExpect(jsonPath("$.code").value("storage.path"));
        folder(workspace, sourceId + "/", false).andExpect(status().isOk())
                .andExpect(jsonPath("$.folders[0].source").value(org.hamcrest.Matchers.startsWith("Q3 planning")));
        folder(workspace, "agents", true).andExpect(status().isOk())
                .andExpect(jsonPath("$.folders[?(@.path == 'agents/')].writable").value(true));
    }

    @Test
    void tuga_uses_storage_only_with_the_tools_a_person_turns_on() throws Exception {
        String workspace = workspaceWithStorage("Tuga reads");
        mvc.perform(get("/api/storage/agents").header(HEADER, workspace))
                .andExpect(jsonPath("$.tools[1].tool").value("read_file"))
                .andExpect(jsonPath("$.tools[1].tuga").value(false));
        mvc.perform(put("/api/storage/agents/tuga-tools").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tools\":[\"list_files\",\"read_file\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools[0].tuga").value(true))
                .andExpect(jsonPath("$.tools[1].tuga").value(true))
                .andExpect(jsonPath("$.tools[2].tuga").value(false));
        mvc.perform(put("/api/storage/agents/tuga-tools").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[\"read_file\",\"write_file\",\"delete_file\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools[2].tuga").value(true))
                .andExpect(jsonPath("$.tools[3].tuga").value(true));
    }

    @Test
    void tuga_writes_only_in_folders_agents_may_write_to_that_a_person_picks() throws Exception {
        String workspace = workspaceWithStorage("Tuga writes");
        folder(workspace, "drafts/", true).andExpect(status().isOk());
        folder(workspace, "contracts/", false).andExpect(status().isOk());

        tugaFolder(workspace, "contracts/", true)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("storage.tuga-folder"));
        tugaFolder(workspace, "elsewhere/", true).andExpect(jsonPath("$.code").value("storage.tuga-folder"));
        tugaFolder(workspace, ".conxist/", true).andExpect(status().isUnprocessableEntity());
        tugaFolder(workspace, "drafts/", true).andExpect(status().isOk())
                .andExpect(jsonPath("$.folders[?(@.path == 'drafts/')].tuga").value(true))
                .andExpect(jsonPath("$.folders[?(@.path == 'contracts/')].tuga").value(false));

        // Agents may no longer write there, so neither may Tuga, and it stays off when agents may again.
        folder(workspace, "drafts/", false).andExpect(status().isOk())
                .andExpect(jsonPath("$.folders[?(@.path == 'drafts/')].tuga").value(false));
        folder(workspace, "drafts/", true).andExpect(status().isOk())
                .andExpect(jsonPath("$.folders[?(@.path == 'drafts/')].tuga").value(false));
        tugaFolder(workspace, "drafts/", true).andExpect(status().isOk());

        // The person presses for a change Tuga proposed: only with the switch on, only in Tuga's folders.
        AgentFiles.Writes writes = new AgentFiles.Writes(MB, 20);
        // Off for Tuga: nothing to propose, and a press for a made-up change is refused.
        assertThat(in(workspace, () -> files.proposeForTuga("write_file",
                Map.of("path", "drafts/plan.md", "text", "The plan."), writes)).change()).isNull();
        tugaChange(workspace, new AgentFiles.Change("write_file", "drafts/plan.md", "The plan.", false, "made-up"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("tuga.change-refused"));
        mvc.perform(put("/api/storage/agents/tuga-tools").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tools\":[\"read_file\",\"write_file\"]}"))
                .andExpect(status().isOk());
        AgentFiles.Change shown = in(workspace, () -> files.proposeForTuga("write_file",
                Map.of("path", "drafts/plan.md", "text", "The plan."), writes)).change();
        assertThat(shown).isNotNull();

        tugaChange(workspace, new AgentFiles.Change("write_file", "drafts/plan.md", "Other text", false, shown.token()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("tuga.change-stale"));
        tugaChange(workspace, shown).andExpect(status().isOk())
                .andExpect(jsonPath("$.path").value("drafts/plan.md"));
        mvc.perform(get("/api/storage/files/text").header(HEADER, workspace).param("path", "drafts/plan.md"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("The plan."));
        // Pressed twice: the file is there now, so the card's "new file" no longer holds.
        tugaChange(workspace, shown).andExpect(jsonPath("$.code").value("tuga.change-stale"));
        assertThat(in(workspace, () -> files.proposeForTuga("write_file",
                Map.of("path", "contracts/x.md", "text", "Hi"), writes)).result().refused())
                .isEqualTo(AgentFiles.Result.OUTSIDE_FOLDERS);
        tugaChange(workspace, new AgentFiles.Change("rename_file", "drafts/plan.md", null, true, "x"))
                .andExpect(status().isBadRequest());

        AgentFiles.Change again = in(workspace, () -> files.proposeForTuga("write_file",
                Map.of("path", "drafts/plan.md", "text", "Again."), writes)).change();
        tugaFolder(workspace, "drafts/", false).andExpect(status().isOk())
                .andExpect(jsonPath("$.folders[?(@.path == 'drafts/')].tuga").value(false));
        tugaChange(workspace, again).andExpect(jsonPath("$.code").value("tuga.change-refused"));
    }

    private org.springframework.test.web.servlet.ResultActions tugaChange(String workspace, AgentFiles.Change change)
            throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of("tool", change.tool(), "path", change.path(),
                "replaces", change.replaces(), "token", change.token()));
        if (change.text() != null) {
            body.put("text", change.text());
        }
        return mvc.perform(post("/api/tuga/changes").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON)
                .content(tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(body)));
    }

    private org.springframework.test.web.servlet.ResultActions tugaFolder(String workspace, String path, boolean on)
            throws Exception {
        return mvc.perform(put("/api/storage/agents/tuga-folders").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content("{\"path\":\"" + path + "\",\"on\":" + on + "}"));
    }

    @Test
    void an_agents_picks_must_be_allowed_and_what_agents_use_cannot_be_taken_away() throws Exception {
        String workspace = workspaceWithStorage("In use");
        folder(workspace, "agents/", true).andExpect(status().isOk());
        String agentId = createAgent(workspace, "Weekly digest");
        saveDraft(workspace, agentId, 1, "[\"list_files\",\"write_file\"]", "[]", "[\"agents/digests/\"]")
                .andExpect(jsonPath("$.problems").value(org.hamcrest.Matchers.hasItem("storage-unavailable")))
                .andExpect(jsonPath("$.definition.storage.write[0]").value("agents/digests/"));

        tools(workspace, "[\"list_files\",\"read_file\",\"write_file\"]").andExpect(status().isOk());
        mvc.perform(get("/api/agents/{id}", agentId).header(HEADER, workspace))
                .andExpect(jsonPath("$.problems").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasItem("storage-unavailable"))));
        mvc.perform(get("/api/storage/agents").header(HEADER, workspace))
                .andExpect(jsonPath("$.tools[?(@.tool == 'write_file')].usedBy[0]").value("Weekly digest"))
                .andExpect(jsonPath("$.folders[0].usedBy[0]").value("Weekly digest"));

        tools(workspace, "[\"list_files\",\"read_file\"]")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("storage.tool-in-use"));
        folder(workspace, "agents/", false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("storage.folder-in-use"));
        mvc.perform(delete("/api/storage/agents/folders").param("path", "agents/").header(HEADER, workspace))
                .andExpect(status().isConflict());
        mvc.perform(delete("/api/storage").header(HEADER, workspace))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("storage.in-use"));

        // Reading a folder inside a writable one needs no more than the workspace's folder.
        saveDraft(workspace, agentId, 2, "[\"list_files\"]", "[\"agents/\"]", "[]")
                .andExpect(jsonPath("$.problems").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasItem("storage-unavailable"))));
        saveDraft(workspace, agentId, 3, "[\"list_files\"]", "[\"contracts/\"]", "[]")
                .andExpect(jsonPath("$.problems").value(org.hamcrest.Matchers.hasItem("storage-unavailable")));
    }

    @Test
    void every_call_stays_inside_the_agents_folders_and_the_runs_write_limits() throws Exception {
        String workspace = workspaceWithStorage("Calls");
        String sourceId = addSource(workspace, "Q3 planning");
        mvc.perform(multipart("/api/sources/{id}/files", sourceId).header(HEADER, workspace)
                .file(new MockMultipartFile("file", "notes.md", "text/markdown",
                        "Ship the explorer first".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated());
        r2.put("uploads/" + workspace + "/contracts/vendor.txt", "secret terms".getBytes(StandardCharsets.UTF_8));
        r2.put("uploads/" + workspace + "/" + sourceId + "/plain.txt", "Board notes".getBytes(StandardCharsets.UTF_8));
        folder(workspace, sourceId + "/", false).andExpect(status().isOk());
        folder(workspace, "agents/", true).andExpect(status().isOk());
        folder(workspace, "contracts/", false).andExpect(status().isOk());
        tools(workspace, "[\"list_files\",\"read_file\",\"write_file\",\"delete_file\"]").andExpect(status().isOk());
        AgentFiles.Reach reach = new AgentFiles.Reach(List.of(sourceId + "/"), List.of("agents/digests/"));
        AgentFiles.Writes writes = new AgentFiles.Writes(MB, 20);

        AgentFiles.Result starts = in(workspace, () -> files.call("list_files", Map.of(), reach, writes));
        assertThat(starts.text()).contains(sourceId + "/", "agents/digests/").doesNotContain("contracts");
        AgentFiles.Result listed = in(workspace, () -> files.call("list_files", Map.of("folder", sourceId + "/"), reach, writes));
        assertThat(listed.error()).isFalse();
        assertThat(listed.text()).contains(sourceId + "/plain.txt");
        assertThat(in(workspace, () -> files.call("read_file", Map.of("path", sourceId + "/plain.txt"), reach, writes)).text())
                .isEqualTo("Board notes");

        // The workspace lets agents read contracts/, but this agent did not pick it.
        AgentFiles.Result outside = in(workspace, () -> files.call("read_file", Map.of("path", "contracts/vendor.txt"), reach, writes));
        assertThat(outside.refused()).isEqualTo(AgentFiles.Result.OUTSIDE_FOLDERS);
        assertThat(outside.text()).doesNotContain("secret terms");
        assertThat(in(workspace, () -> files.call("list_files", Map.of("folder", "../"), reach, writes)).error()).isTrue();
        AgentFiles.Reach greedy = new AgentFiles.Reach(List.of(), List.of(sourceId + "/"));
        assertThat(in(workspace, () -> files.call("write_file", Map.of("path", sourceId + "/summary.md", "text", "x"), greedy, writes)).refused())
                .isEqualTo(AgentFiles.Result.SOURCE_FOLDER);
        assertThat(in(workspace, () -> files.call("write_file", Map.of("path", "agents/other.md", "text", "x"), reach, writes)).refused())
                .isEqualTo(AgentFiles.Result.OUTSIDE_FOLDERS);

        AgentFiles.Result wrote = in(workspace, () -> files.call("write_file",
                Map.of("path", "agents/digests/2026-11-29.md", "text", "# Digest"), reach, writes));
        assertThat(wrote.error()).isFalse();
        assertThat(wrote.wrote()).isTrue();
        assertThat(new String(r2.objects().get(stored(workspace, "agents/digests/2026-11-29.md")), StandardCharsets.UTF_8))
                .isEqualTo("# Digest");

        AgentFiles.Result large = in(workspace, () -> files.call("write_file",
                Map.of("path", "agents/digests/big.md", "text", "x".repeat(11)), reach, new AgentFiles.Writes(10, 20)));
        assertThat(large.refused()).isEqualTo(AgentFiles.Result.FILE_TOO_LARGE);
        assertThat(large.detail()).isEqualTo("10");
        assertThat(in(workspace, () -> files.call("write_file", Map.of("path", "agents/digests/b.md", "text", "x"), reach,
                new AgentFiles.Writes(MB, 0))).refused()).isEqualTo(AgentFiles.Result.WRITES_USED);
        assertThat(r2.objects()).doesNotContainKeys(stored(workspace, "agents/digests/big.md"),
                stored(workspace, "agents/digests/b.md"));

        assertThat(in(workspace, () -> files.call("delete_file", Map.of("path", "agents/digests/2026-11-29.md"), reach,
                new AgentFiles.Writes(MB, 0))).refused()).as("0 files per run stops deletes too")
                .isEqualTo(AgentFiles.Result.WRITES_USED);
        AgentFiles.Result deleted = in(workspace, () -> files.call("delete_file", Map.of("path", "agents/digests/2026-11-29.md"),
                reach, writes));
        assertThat(deleted.error()).isFalse();
        assertThat(deleted.wrote()).as("a delete counts against the run's writes").isTrue();
        assertThat(r2.objects()).doesNotContainKey(stored(workspace, "agents/digests/2026-11-29.md"));

        tools(workspace, "[\"list_files\"]").andExpect(status().isOk());
        assertThat(in(workspace, () -> files.call("read_file", Map.of("path", sourceId + "/plain.txt"), reach, writes)).refused())
                .isEqualTo(AgentFiles.Result.NOT_ALLOWED);
        assertThat(in(workspace, () -> files.offer(List.of("list_files", "read_file", "write_file"))))
                .extracting(AgentFiles.Tool::modelName).containsExactly("storage_list_files");
    }

    @Test
    void an_agent_never_reaches_another_workspaces_files_in_the_same_bucket() throws Exception {
        String a = workspaceWithStorage("Theirs");
        String b = workspaceWithStorage("Mine");
        r2.put("uploads/" + a + "/agents/secret.txt", "their plans".getBytes(StandardCharsets.UTF_8));
        for (String workspace : List.of(a, b)) {
            folder(workspace, "agents/", true).andExpect(status().isOk());
            tools(workspace, "[\"list_files\",\"read_file\",\"write_file\",\"delete_file\"]").andExpect(status().isOk());
        }
        AgentFiles.Reach reach = new AgentFiles.Reach(List.of("agents/"), List.of("agents/"));
        AgentFiles.Writes writes = new AgentFiles.Writes(MB, 20);

        // The same names in workspace B are B's own folder: A's file isn't there.
        assertThat(in(b, () -> files.call("list_files", Map.of("folder", "agents/"), reach, writes)).text())
                .doesNotContain("secret");
        AgentFiles.Result read = in(b, () -> files.call("read_file", Map.of("path", "agents/secret.txt"), reach, writes));
        assertThat(read.error()).isTrue();
        assertThat(read.text()).doesNotContain("their plans");
        // A's id as a folder is only a folder inside B's, outside this agent's.
        assertThat(in(b, () -> files.call("read_file", Map.of("path", a + "/agents/secret.txt"), reach, writes)).refused())
                .isEqualTo(AgentFiles.Result.OUTSIDE_FOLDERS);
        assertThat(in(b, () -> files.call("read_file", Map.of("path", "../" + a + "/agents/secret.txt"), reach, writes)).error())
                .isTrue();
        assertThat(in(b, () -> files.call("delete_file", Map.of("path", "agents/secret.txt"), reach, writes)).error()).isTrue();
        assertThat(new String(r2.objects().get(stored(a, "agents/secret.txt")), StandardCharsets.UTF_8)).isEqualTo("their plans");
        assertThat(r2.objects().keySet()).noneMatch(key -> key.contains(b + "/" + a));
    }

    @Test
    void a_file_a_source_holds_is_never_replaced_or_deleted_for_an_agent() throws Exception {
        String workspace = workspaceWithStorage("Held");
        String sourceId = addSource(workspace, "Q3 planning");
        mvc.perform(multipart("/api/sources/{id}/files", sourceId).header(HEADER, workspace)
                .file(new MockMultipartFile("file", "notes.md", "text/markdown",
                        "Ship the explorer first".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isCreated());
        String prefix = stored(workspace, sourceId + "/");
        String key = r2.objects().keySet().stream().filter(k -> k.startsWith(prefix)).findFirst().orElseThrow();
        String path = key.substring(stored(workspace, "").length());
        byte[] before = r2.objects().get(key);

        // Even if an agent's folders reached it, the storage itself refuses.
        assertThatThrownBy(() -> in(workspace, () -> browse.write(path, "x".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOfSatisfying(RuleViolation.class, e -> assertThat(e.code()).isEqualTo("storage.source-file"));
        assertThatThrownBy(() -> in(workspace, () -> {
            browse.remove(path);
            return null;
        })).isInstanceOfSatisfying(RuleViolation.class, e -> assertThat(e.code()).isEqualTo("storage.source-file"));
        assertThat(r2.objects().get(key)).isEqualTo(before);
    }

    /** An object's key as the fake R2 keeps it: its bucket, then the key. */
    private static String stored(String workspace, String path) {
        return FakeR2Server.BUCKET + "/uploads/" + workspace + "/" + path;
    }

    /** Runs the call inside a request for the workspace, as a run does. */
    private static <T> T in(String workspace, Supplier<T> call) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HEADER, workspace);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        SecurityContextHolder.getContext().setAuthentication(TestPersonConfiguration.signedIn(TestPersonConfiguration.TEST_PERSON));
        try {
            return call.get();
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private String workspaceWithStorage(String name) throws Exception {
        String body = mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + " " + java.util.UUID.randomUUID().toString().substring(0, 6) + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String workspace = JsonPath.read(body, "$.id");
        mvc.perform(put("/api/storage").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"accountId":"%s","bucket":"%s","folder":"uploads/","accessKeyId":"%s","secret":"%s"}
                                """.formatted(FakeR2Server.ACCOUNT_ID, FakeR2Server.BUCKET, FakeR2Server.ACCESS_KEY_ID,
                                FakeR2Server.SECRET)))
                .andExpect(status().isOk());
        return workspace;
    }

    private String addSource(String workspace, String name) throws Exception {
        String body = mvc.perform(post("/api/sources").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"UPLOAD\",\"name\":\"" + name + " " + java.util.UUID.randomUUID().toString().substring(0, 6) + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private String createAgent(String workspace, String name) throws Exception {
        String body = mvc.perform(post("/api/agents").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private org.springframework.test.web.servlet.ResultActions saveDraft(String workspace, String agentId, long revision,
            String tools, String read, String write) throws Exception {
        return mvc.perform(put("/api/agents/{id}", agentId).header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"revision":%d,"definition":{"name":"Weekly digest","instructions":"Write a digest.",
                        "storage":{"tools":%s,"read":%s,"write":%s}}}
                        """.formatted(revision, tools, read, write)))
                .andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions tools(String workspace, String tools) throws Exception {
        return mvc.perform(put("/api/storage/agents/tools").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content("{\"tools\":" + tools + "}"));
    }

    private org.springframework.test.web.servlet.ResultActions folder(String workspace, String path, boolean writable)
            throws Exception {
        return mvc.perform(put("/api/storage/agents/folders").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"path\":\"" + path + "\",\"writable\":" + writable + "}"));
    }
}
