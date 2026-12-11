package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import com.conxist.testing.FakeAtlassianServer;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Bitbucket end to end (ADR 0057): added from the list's Repositories, signed in to the person's own Atlassian
 * organization through Atlassian's MCP server, only Bitbucket's reads offered out of every tool it lists, and the same
 * repository view as GitHub's, read live from the fake.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class BitbucketRepositoriesIntegrationTest {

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
    FakeAtlassianServer atlassian;

    @Test
    void bitbucket_is_a_repository_offering_only_its_reads_out_of_every_tool_listed() throws Exception {
        String workspace = workspace("Bitbucket sign-in");
        mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andExpect(jsonPath("$.servers[?(@.id == 'bitbucket')].group").value(Matchers.contains("REPOSITORIES")));

        String started = connect(workspace).andExpect(jsonPath("$.status").value("SIGNING_IN"))
                .andReturn().getResponse().getContentAsString();
        String signInUrl = JsonPath.read(started, "$.signInUrl");
        // The token is for the server, not for its way of listing tools.
        assertThat(UriComponentsBuilder.fromUriString(signInUrl).build().getQueryParams().getFirst("resource"))
                .isEqualTo(atlassian.mcpUrl().toString().replace("?tools=all", ""));
        // Atlassian lists Jira's and Bitbucket's writes too; ConXist asks only for Bitbucket's reads.
        assertThat(UriComponentsBuilder.fromUriString(signInUrl).build().getQueryParams().getFirst("scope"))
                .isEqualTo("read:bitbucket:agent-interface%20offline_access");
        signIn(signInUrl);

        String ready = mvc.perform(get("/api/mcps/connections/{id}", (String) JsonPath.read(started, "$.id"))
                        .header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("READY"))
                // Atlassian marks none read-only; ConXist's own list holds only reads, so they come ticked.
                .andExpect(jsonPath("$.tools[?(@.name == 'listBitbucketRepoCommits')].readOnly")
                        .value(Matchers.contains(true)))
                .andReturn().getResponse().getContentAsString();
        assertThat(ready).contains("listBitbucketRepositories", "getBitbucketRepoPullRequestDiff")
                .doesNotContain("getJiraThing", "mergeBitbucketRepoPullRequest", "createBitbucketRepoCommit",
                        "createBitbucketRepoPullRequest", "listBitbucketRepoPipelines");
    }

    @Test
    void the_view_reads_code_pull_requests_and_commits_live() throws Exception {
        String workspace = workspace("Bitbucket view");
        String server = addBitbucket(workspace);
        mvc.perform(get("/api/mcps/{id}", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.view").value("bitbucket"))
                .andExpect(jsonPath("$.roles").value(Matchers.contains("REPOSITORY", "TOOL")));

        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app", "acme/api")))
                .andExpect(jsonPath("$.chooseAddress").value(""));
        mvc.perform(repo(server, workspace, "/branches", "acme/web-app"))
                .andExpect(jsonPath("$").value(Matchers.contains("main", "feat/csv-export")));
        // No branch named: the repository's own.
        mvc.perform(repo(server, workspace, "/folder", "acme/web-app"))
                .andExpect(jsonPath("$[0].name").value("src"))
                .andExpect(jsonPath("$[0].folder").value(true))
                .andExpect(jsonPath("$[1].name").value("README.md"))
                .andExpect(jsonPath("$[1].size").value(120));
        mvc.perform(repo(server, workspace, "/file", "acme/web-app").param("ref", "feat/csv-export")
                        .param("path", "README.md"))
                .andExpect(jsonPath("$.text").value(Matchers.startsWith("# Web app")));
        mvc.perform(repo(server, workspace, "/file", "acme/web-app").param("ref", "main").param("path", "logo.png"))
                .andExpect(jsonPath("$.text").doesNotExist());
        mvc.perform(repo(server, workspace, "/pulls", "acme/web-app"))
                .andExpect(jsonPath("$[0].number").value(12))
                .andExpect(jsonPath("$[0].state").value("open"))
                .andExpect(jsonPath("$[0].author").value("Sam Lee"));
        mvc.perform(repo(server, workspace, "/pulls", "acme/web-app").param("open", "false"))
                .andExpect(jsonPath("$[*].number").value(Matchers.contains(10, 9)))
                .andExpect(jsonPath("$[*].state").value(Matchers.contains("closed", "merged")));
        mvc.perform(repo(server, workspace, "/pulls/12", "acme/web-app"))
                .andExpect(jsonPath("$.pull.into").value("main"))
                .andExpect(jsonPath("$.pull.from").value("feat/csv-export"))
                .andExpect(jsonPath("$.pull.additions").value(2))
                .andExpect(jsonPath("$.pull.deletions").value(1))
                .andExpect(jsonPath("$.pull.changedFiles").value(1))
                .andExpect(jsonPath("$.diff").value(Matchers.containsString("+new line")));
        // A commit shows its author's name, never the email in the author line.
        String commits = mvc.perform(repo(server, workspace, "/commits", "acme/web-app").param("ref", "main"))
                .andExpect(jsonPath("$[0].author").value("Sam Lee"))
                .andReturn().getResponse().getContentAsString();
        assertThat(commits).doesNotContain("sam@acme.test");
        assertThat(atlassian.calls).doesNotContain("mergeBitbucketRepoPullRequest", "createBitbucketRepoCommit");
    }

    @Test
    void a_repository_outside_the_connection_is_refused() throws Exception {
        String workspace = workspace("Bitbucket guarded");
        String server = addBitbucket(workspace);
        mvc.perform(repo(server, workspace, "/file", "acme/web-app").param("path", "../../etc/passwd"))
                .andExpect(status().isNotFound());
        mvc.perform(repo(server, workspace, "/pulls", "someone/else"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("repo.unreachable"));
    }

    private MockHttpServletRequestBuilder repo(String server, String workspace, String path, String repository) {
        return get("/api/mcps/{id}/repo" + path, server).header(HEADER, workspace).param("repo", repository);
    }

    private String addBitbucket(String workspace) throws Exception {
        String started = connect(workspace).andReturn().getResponse().getContentAsString();
        signIn(JsonPath.read(started, "$.signInUrl"));
        String connection = JsonPath.read(started, "$.id");
        return JsonPath.read(mvc.perform(post("/api/mcps").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + connection + "\",\"name\":\"Bitbucket\",\"allowedTools\":["
                                + "\"listBitbucketWorkspaces\",\"listBitbucketRepositories\",\"getBitbucketRepository\","
                                + "\"getBitbucketRepoFileContent\",\"listBitbucketRepoCommits\","
                                + "\"listBitbucketRepoPullRequests\",\"getBitbucketRepoPullRequest\","
                                + "\"getBitbucketRepoPullRequestDiff\"]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** Atlassian's sign-in page approves at once; this follows it back to ConXist's callback. */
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

    private org.springframework.test.web.servlet.ResultActions connect(String workspace) throws Exception {
        return mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content("{\"address\":\"" + atlassian.mcpUrl() + "\"}"));
    }

    private String workspace(String name) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }
}
