package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import com.conxist.connectors.LiveRepositories;
import com.conxist.platform.WorkspaceScope;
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

    @Autowired
    LiveRepositories repositories;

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
    void a_flow_runs_now_on_a_repositorys_newest_pull_request_or_its_newest_commits() throws Exception {
        String workspace = workspace("GitHub in flows");
        String server = addGitHub(workspace);
        String agent = readyAgent(workspace);
        String flow = JsonPath.read(mvc.perform(post("/api/flows").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Reviews\",\"description\":\"\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        // Added from the Add menu, the box has no repository yet.
        drawing(workspace, flow, 1, server, "null", "PULL_REQUESTS", agent)
                .andExpect(jsonPath("$.problems[0].code").value("repository-not-picked"));
        drawing(workspace, flow, 2, server, "\"acme/web-app\"", "PULL_REQUESTS", agent)
                .andExpect(jsonPath("$.graph.boxes[0].source.repository.name").value("acme/web-app"))
                .andExpect(jsonPath("$.problems").isEmpty());

        String run = JsonPath.read(mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.run.id");
        String ended = waitForEnd(workspace, flow, run);
        assertThat((String) JsonPath.read(ended, "$.run.status")).isEqualTo("DONE");
        assertThat((String) JsonPath.read(ended, "$.run.ranOn")).isEqualTo("Pull request #412");
        assertThat(ended).doesNotContain("Add CSV export to reports");

        drawing(workspace, flow, 3, server, "\"acme/web-app\"", "COMMITS", agent)
                .andExpect(jsonPath("$.problems").isEmpty());
        run = JsonPath.read(mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.run.id");
        ended = waitForEnd(workspace, flow, run);
        assertThat((String) JsonPath.read(ended, "$.run.status")).isEqualTo("DONE");
        assertThat((String) JsonPath.read(ended, "$.run.ranOn")).startsWith("Commits on main up to ");

        // Another workspace's flow cannot read this workspace's connection, even by its id.
        String other = workspace("Someone else's flows");
        String theirAgent = readyAgent(other);
        String theirFlow = JsonPath.read(mvc.perform(post("/api/flows").header(HEADER, other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Reviews\",\"description\":\"\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        drawing(other, theirFlow, 1, server, "\"acme/web-app\"", "PULL_REQUESTS", theirAgent)
                .andExpect(jsonPath("$.problems[0].code").value("source-unavailable"));
        mvc.perform(post("/api/flows/{id}/runs", theirFlow).header(HEADER, other))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void a_continued_run_reads_again_the_pull_request_or_commits_it_read_and_nothing_for_an_id_it_cannot_read()
            throws Exception {
        String workspace = workspace("GitHub read again");
        UUID server = UUID.fromString(addGitHub(workspace));
        UUID id = UUID.fromString(workspace);
        java.util.function.Function<String, Optional<String>> again =
                item -> WorkspaceScope.run(id, () -> repositories.text(server, "acme/web-app", item));

        assertThat(again.apply("pull:412")).hasValueSatisfying(text -> assertThat(text)
                .contains("Pull request #412: Add CSV export to reports"));
        assertThat(again.apply("commits:1f3a9c2d")).hasValueSatisfying(text -> assertThat(text)
                .contains("Commit 1f3a9c2"));
        // An id that is no pull request number, a sha that is no ref, or another kind of id reads nothing; a pull
        // request the host no longer shows fails the box with the view's own reason.
        assertThat(again.apply("pull:0")).isEmpty();
        assertThat(again.apply("pull:x")).isEmpty();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> again.apply("pull:9999"))
                .isInstanceOfSatisfying(com.conxist.platform.Conflict.class,
                        refused -> assertThat(refused.code()).isEqualTo("repo.unreachable"));
        assertThat(again.apply("commits:../main")).isEmpty();
        assertThat(again.apply("tag:v1")).isEmpty();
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

    private ResultActions drawing(String workspace, String flow, int revision, String server, String repository,
            String reads, String agent) throws Exception {
        return mvc.perform(put("/api/flows/{id}", flow).header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"revision":%d,"name":"Reviews","description":"","graph":{"runs":{"on":"BY_HAND"},
                        "boxes":[
                        {"id":"src","kind":"SOURCE","x":20,"y":100,"source":{"connectionId":"%s",
                         "repository":{"name":%s,"reads":"%s","branch":"main"}}},
                        {"id":"agent","kind":"AGENT","x":260,"y":100,"agent":{"agentId":"%s"}}],
                        "lines":[{"from":"src","to":"agent"}]}}
                        """.formatted(revision, server, repository, reads, agent)))
                .andExpect(status().isOk());
    }

    private String readyAgent(String workspace) throws Exception {
        String agent = JsonPath.read(mvc.perform(post("/api/agents").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Reviewer\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(put("/api/agents/{id}", agent).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"revision":1,"definition":{"name":"Reviewer","purpose":"","instructions":"Review it.",
                                "skills":[],"tools":[],
                                "model":{"provider":"anthropic","model":"claude-haiku-5-5","effort":"LOW"}}}
                                """))
                .andExpect(jsonPath("$.problems").isEmpty());
        return agent;
    }

    private String waitForEnd(String workspace, String flow, String run) throws Exception {
        for (int tries = 0; tries < 150; tries++) {
            String body = mvc.perform(get("/api/flows/{id}/runs/{run}", flow, run).header(HEADER, workspace))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            if (!"RUNNING".equals(JsonPath.read(body, "$.run.status"))) {
                return body;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The run did not end");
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
