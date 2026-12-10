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
 * A workspace that added Atlassian's MCP server before Bitbucket was offered (ADR 0062): Add › Bitbucket moves that
 * connection to Bitbucket's address with the sign-in it has, so there is no second row, no second sign-in and no name
 * clash.
 */
@SpringBootTest(properties = "conxist.connectors.own-servers=true")
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class BitbucketReusesAtlassianIntegrationTest {

    private static final String HEADER = WorkspaceHeaderConfiguration.HEADER;
    private static final String BITBUCKET_READS = "[\"listBitbucketWorkspaces\",\"listBitbucketRepositories\","
            + "\"getBitbucketRepository\",\"getBitbucketRepoFileContent\",\"listBitbucketRepoCommits\","
            + "\"listBitbucketRepoPullRequests\",\"getBitbucketRepoPullRequest\",\"getBitbucketRepoPullRequestDiff\"]";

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
    void bitbucket_moves_the_atlassian_connection_the_workspace_has_and_keeps_its_sign_in() throws Exception {
        String workspace = workspace("Atlassian first");
        String server = addAtlassian(workspace);

        mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andExpect(jsonPath("$.servers[?(@.id == 'bitbucket')].serverId").value(Matchers.contains(Matchers.nullValue())))
                .andExpect(jsonPath("$.servers[?(@.id == 'bitbucket')].sameService.id").value(Matchers.contains(server)))
                .andExpect(jsonPath("$.servers[?(@.id == 'bitbucket')].sameService.name")
                        .value(Matchers.contains("atlassian-mcp-server")));

        // Ready at once: the connection's own sign-in reaches Bitbucket's address.
        String ready = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serverId\":\"" + server + "\",\"address\":\"" + atlassian.mcpUrl() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.serverId").value(server))
                .andReturn().getResponse().getContentAsString();
        assertThat(ready).contains("listBitbucketRepositories").doesNotContain("executeRead", "getJiraThing");

        mvc.perform(post("/api/mcps/{id}/move", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\",\"name\":\"atlassian-mcp-server\","
                                + "\"allowedTools\":" + BITBUCKET_READS + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(server))
                .andExpect(jsonPath("$.name").value("atlassian-mcp-server"))
                .andExpect(jsonPath("$.address").value(atlassian.mcpUrl().toString()))
                .andExpect(jsonPath("$.view").value("bitbucket"))
                .andExpect(jsonPath("$.roles").value(Matchers.contains("SOURCE", "TOOL")));

        mvc.perform(get("/api/mcps").header(HEADER, workspace)).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andExpect(jsonPath("$.servers[?(@.id == 'bitbucket')].serverId").value(Matchers.contains(server)));
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app", "acme/api")));
    }

    @Test
    void a_sign_in_without_bitbuckets_scopes_asks_to_sign_in_again_before_the_move() throws Exception {
        String workspace = workspace("Atlassian without Bitbucket");
        atlassian.grantBitbucket(false);
        String server;
        try {
            server = addAtlassian(workspace);
        } finally {
            atlassian.grantBitbucket(true);
        }

        // The row's sign-in reaches no Bitbucket tool there: sign in again rather than offer nothing.
        String started = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serverId\":\"" + server + "\",\"address\":\"" + atlassian.mcpUrl() + "\"}"))
                .andExpect(jsonPath("$.status").value("SIGNING_IN"))
                .andReturn().getResponse().getContentAsString();
        signIn(JsonPath.read(started, "$.signInUrl"));
        String ready = mvc.perform(get("/api/mcps/connections/{id}", (String) JsonPath.read(started, "$.id"))
                        .header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("READY"))
                .andReturn().getResponse().getContentAsString();
        assertThat(ready).contains("listBitbucketRepositories");

        mvc.perform(post("/api/mcps/{id}/move", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\",\"name\":\"Bitbucket\","
                                + "\"allowedTools\":" + BITBUCKET_READS + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.view").value("bitbucket"));
        // The new sign-in replaced the old one, so the view reads Bitbucket.
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app", "acme/api")));
    }

    @Test
    void a_connection_is_not_moved_to_another_service_nor_signed_in_again_by_a_move() throws Exception {
        String workspace = workspace("Atlassian guarded");
        String server = addAtlassian(workspace);
        String plaud = JsonPath.<java.util.List<String>>read(mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andReturn().getResponse().getContentAsString(), "$.servers[?(@.id == 'plaud')].address").getFirst();
        mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serverId\":\"" + server + "\",\"address\":\"" + plaud + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.not-same-service"));

        String ready = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serverId\":\"" + server + "\",\"address\":\"" + atlassian.mcpUrl() + "\"}"))
                .andReturn().getResponse().getContentAsString();
        // A move's connection carries no sign-in of its own: it never replaces the server's.
        mvc.perform(post("/api/mcps/{id}/credential", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.connection-for-server"));
    }

    /** Added by its address while a person could still add any server: Atlassian's v2 address, without a query. */
    private String addAtlassian(String workspace) throws Exception {
        String started = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"address\":\"" + atlassian.mcpUrl().toString().replace("?tools=all", "") + "\"}"))
                .andExpect(jsonPath("$.status").value("SIGNING_IN"))
                .andReturn().getResponse().getContentAsString();
        signIn(JsonPath.read(started, "$.signInUrl"));
        return JsonPath.read(mvc.perform(post("/api/mcps").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(started, "$.id")
                                + "\",\"name\":\"atlassian-mcp-server\",\"allowedTools\":[\"discover\"]}"))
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

    private String workspace(String name) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }
}
