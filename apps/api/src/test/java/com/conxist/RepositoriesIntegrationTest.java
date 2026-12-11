package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import com.conxist.testing.FakeGitHubServer;
import com.conxist.testing.FakePlaudConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Repositories end to end (ADR 0055): GitHub is added from the list, signed in through ConXist's own GitHub App, its
 * tools offered without merge, push or delete, and its view reads the code, pull requests and commits of the
 * repositories the app was given, live from the fake GitHub.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class RepositoriesIntegrationTest {

    private static final String HEADER = WorkspaceHeaderConfiguration.HEADER;

    @TempDir
    static Path uploads;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("conxist.capture.storage-root", () -> uploads.toString());
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    FakeGitHubServer github;

    @Test
    void github_is_listed_as_a_repository_and_signs_in_through_conxists_app() throws Exception {
        String workspace = workspace("GitHub sign-in");
        mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andExpect(jsonPath("$.servers[?(@.id == 'github')].group").value(Matchers.contains("REPOSITORIES")));

        String started = connect(workspace).andExpect(jsonPath("$.status").value("SIGNING_IN"))
                .andReturn().getResponse().getContentAsString();
        String signInUrl = JsonPath.read(started, "$.signInUrl");
        assertThat(signInUrl).startsWith(github.base() + "/login/oauth/authorize")
                .contains("client_id=" + FakeGitHubServer.CLIENT_ID).doesNotContain("client_secret")
                .doesNotContain(FakeGitHubServer.CLIENT_SECRET);
        signIn(signInUrl);

        String connection = JsonPath.read(started, "$.id");
        String ready = mvc.perform(get("/api/mcps/connections/{id}", connection).header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("READY"))
                .andReturn().getResponse().getContentAsString();
        assertThat(ready).contains("get_file_contents", "pull_request_read")
                .doesNotContain("create_pull_request", "merge_pull_request", "push_files", "delete_file");
    }

    @Test
    void the_view_reads_code_pull_requests_and_commits_live() throws Exception {
        String workspace = workspace("GitHub view");
        String server = addGitHub(workspace);
        mvc.perform(get("/api/mcps/{id}", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.view").value("github"))
                .andExpect(jsonPath("$.roles").value(Matchers.contains("REPOSITORY", "TOOL")));

        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app", "acme/api")))
                .andExpect(jsonPath("$.chooseAddress").value(
                        github.base() + "/apps/" + FakeGitHubServer.APP_SLUG + "/installations/new"));
        mvc.perform(repo(server, workspace, "/branches", "acme/web-app"))
                .andExpect(jsonPath("$").value(Matchers.contains("main", "release/4.2")));
        mvc.perform(repo(server, workspace, "/folder", "acme/web-app").param("ref", "main"))
                .andExpect(jsonPath("$[0].name").value("src"))
                .andExpect(jsonPath("$[0].folder").value(true))
                .andExpect(jsonPath("$[1].name").value("README.md"));
        // A file's text is data: shown as it is, never followed.
        mvc.perform(repo(server, workspace, "/file", "acme/web-app").param("ref", "main").param("path", "README.md"))
                .andExpect(jsonPath("$.text").value(Matchers.startsWith("# Web app")));
        mvc.perform(repo(server, workspace, "/file", "acme/web-app").param("path", "logo.png"))
                .andExpect(jsonPath("$.text").doesNotExist());
        mvc.perform(repo(server, workspace, "/pulls", "acme/web-app"))
                .andExpect(jsonPath("$[0].number").value(412))
                .andExpect(jsonPath("$[0].author").value("sam"));
        mvc.perform(repo(server, workspace, "/pulls", "acme/web-app").param("open", "false"))
                .andExpect(jsonPath("$[0].state").value("merged"));
        mvc.perform(repo(server, workspace, "/pulls/412", "acme/web-app"))
                .andExpect(jsonPath("$.pull.into").value("main"))
                .andExpect(jsonPath("$.pull.from").value("feat/csv-export"))
                .andExpect(jsonPath("$.diff").value(Matchers.containsString("Export CSV")));
        mvc.perform(repo(server, workspace, "/commits", "acme/web-app"))
                .andExpect(jsonPath("$[0].message").value("Add CSV export button"))
                .andExpect(jsonPath("$[0].author").value("sam"));
    }

    @Test
    void a_token_pasted_instead_of_the_app_reads_the_tokens_repositories() throws Exception {
        String workspace = workspace("GitHub token with the app set");
        String connection = JsonPath.read(mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"address\":\"" + github.mcpUrl()
                                + "\",\"token\":\"" + FakeGitHubServer.TOKEN + "_abc\"}"))
                .andExpect(jsonPath("$.status").value("READY")).andReturn().getResponse().getContentAsString(), "$.id");
        String server = JsonPath.read(mvc.perform(post("/api/mcps").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + connection + "\",\"name\":\"GitHub\",\"allowedTools\":["
                                + "\"list_branches\"]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app")))
                .andExpect(jsonPath("$.chooseAddress").value(github.base() + "/settings/personal-access-tokens"));
    }

    @Test
    void a_path_out_of_the_repository_or_another_workspace_is_refused() throws Exception {
        String workspace = workspace("GitHub guarded");
        String server = addGitHub(workspace);
        mvc.perform(repo(server, workspace, "/file", "acme/web-app").param("path", "../../etc/passwd"))
                .andExpect(status().isNotFound());
        mvc.perform(repo(server, workspace, "/folder", "acme/web-app").param("ref", "main/../x"))
                .andExpect(status().isNotFound());
        mvc.perform(repo(server, workspace, "/branches", "not a repo"))
                .andExpect(status().isNotFound());
        mvc.perform(repo(server, workspace, "/branches", "acme/.."))
                .andExpect(status().isNotFound());
        mvc.perform(repo(server, workspace, "/commits", "acme/web-app").param("ref", "/main"))
                .andExpect(status().isNotFound());
        mvc.perform(repo(server, workspace, "/file", "acme/web-app").param("path", "src\\main.ts"))
                .andExpect(status().isNotFound());
        mvc.perform(repo(server, workspace, "/pulls", "someone/else"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("repo.unreachable"));
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace("Someone else")))
                .andExpect(status().isNotFound());
    }

    @Test
    void a_code_github_refuses_leaves_the_connection_failed() throws Exception {
        String workspace = workspace("GitHub refused");
        String started = connect(workspace).andReturn().getResponse().getContentAsString();
        String state = UriComponentsBuilder.fromUriString(JsonPath.read(started, "$.signInUrl")).build()
                .getQueryParams().getFirst("state");
        // GitHub answers a bad code with 200 and an error.
        mvc.perform(get("/api/mcps/callback").queryParam("code", "not-a-code").queryParam("state",
                java.net.URLDecoder.decode(state, StandardCharsets.UTF_8))).andExpect(status().isOk());
        mvc.perform(get("/api/mcps/connections/{id}", (String) JsonPath.read(started, "$.id")).header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error").value("sign-in-refused"));
    }

    @Test
    void an_expired_sign_in_is_refreshed_with_the_apps_secret() throws Exception {
        String workspace = workspace("GitHub refresh");
        String server = addGitHub(workspace);
        github.expireAccessTokens();
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositories.length()").value(2));
        mvc.perform(repo(server, workspace, "/branches", "acme/api")).andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder repo(String server,
            String workspace, String path, String repository) {
        return get("/api/mcps/{id}/repo" + path, server).header(HEADER, workspace).param("repo", repository);
    }

    private String addGitHub(String workspace) throws Exception {
        String started = connect(workspace).andReturn().getResponse().getContentAsString();
        signIn(JsonPath.read(started, "$.signInUrl"));
        String connection = JsonPath.read(started, "$.id");
        return JsonPath.read(mvc.perform(post("/api/mcps").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + connection + "\",\"name\":\"GitHub\",\"allowedTools\":["
                                + "\"get_file_contents\",\"list_branches\",\"list_commits\",\"list_pull_requests\","
                                + "\"pull_request_read\"]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** GitHub's sign-in page approves at once; this follows it back to ConXist's callback. */
    private void signIn(String signInUrl) throws Exception {
        HttpResponse<Void> page = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
                .send(HttpRequest.newBuilder(URI.create(signInUrl)).build(), HttpResponse.BodyHandlers.discarding());
        assertThat(page.statusCode()).isEqualTo(302);
        var back = UriComponentsBuilder.fromUriString(page.headers().firstValue("Location").orElseThrow()).build();
        var callback = get("/api/mcps/callback");
        back.getQueryParams().forEach((name, values) -> callback.queryParam(name,
                java.net.URLDecoder.decode(values.getFirst(), StandardCharsets.UTF_8)));
        mvc.perform(callback).andExpect(status().isOk());
    }

    private ResultActions connect(String workspace) throws Exception {
        return mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content("{\"address\":\"" + github.mcpUrl() + "\"}"));
    }

    private String workspace(String name) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }
}
