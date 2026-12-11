package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
 * A workspace that added Atlassian's MCP server before Bitbucket was offered (ADR 0065, which replaces ADR 0062's move):
 * Add › Bitbucket gives that connection the Repository role. It keeps its address, its tools and their ticks, so the
 * agents using them go on; it reads Bitbucket with the sign-in it has, so there is no second row and no second sign-in.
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
    void bitbucket_makes_the_atlassian_connection_a_repository_too_and_keeps_everything_it_had() throws Exception {
        String workspace = workspace("Atlassian first");
        String server = addAtlassian(workspace);
        String own = atlassian.mcpUrl().toString().replace("?tools=all", "");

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

        mvc.perform(post("/api/mcps/{id}/repository", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\",\"allowedTools\":"
                                + BITBUCKET_READS + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(server))
                .andExpect(jsonPath("$.name").value("atlassian-mcp-server"))
                .andExpect(jsonPath("$.address").value(own))
                .andExpect(jsonPath("$.view").value("bitbucket"))
                .andExpect(jsonPath("$.roles").value(Matchers.contains("REPOSITORY", "TOOL")))
                .andExpect(jsonPath("$.tools[?(@.name == 'discover')].allowed").value(Matchers.contains(true)))
                .andExpect(jsonPath("$.tools[?(@.name == 'executeRead')]").isNotEmpty())
                .andExpect(jsonPath("$.tools[?(@.name == 'listBitbucketRepositories')].allowed")
                        .value(Matchers.contains(true)));

        mvc.perform(get("/api/mcps").header(HEADER, workspace)).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andExpect(jsonPath("$.servers[?(@.id == 'bitbucket')].serverId").value(Matchers.contains(server)));
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app", "acme/api")));

        // Checked again, it lists both: its own address's tools and Bitbucket's.
        mvc.perform(post("/api/mcps/{id}/check", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.works").value(true))
                .andExpect(jsonPath("$.server.tools[?(@.name == 'discover')].allowed").value(Matchers.contains(true)))
                .andExpect(jsonPath("$.server.tools[?(@.name == 'listBitbucketRepositories')].allowed")
                        .value(Matchers.contains(true)));
    }

    @Test
    void taking_repository_off_drops_bitbucket_and_keeps_the_connection() throws Exception {
        String workspace = workspace("Atlassian off again");
        String server = addAtlassian(workspace);
        String ready = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serverId\":\"" + server + "\",\"address\":\"" + atlassian.mcpUrl() + "\"}"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/mcps/{id}/repository", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\",\"allowedTools\":"
                                + BITBUCKET_READS + "}"))
                .andExpect(status().isOk());

        mvc.perform(put("/api/mcps/{id}/roles", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"TOOL\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles").value(Matchers.contains("TOOL")))
                .andExpect(jsonPath("$.view").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.playable").value(Matchers.contains("TOOL")))
                .andExpect(jsonPath("$.tools[?(@.name == 'listBitbucketRepositories')]").isEmpty())
                .andExpect(jsonPath("$.tools[?(@.name == 'discover')].allowed").value(Matchers.contains(true)));
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("repo.not-a-repository"));
        // Repository comes back only through Add, which checks the sign-in reaches Bitbucket.
        mvc.perform(put("/api/mcps/{id}/roles", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"REPOSITORY\",\"TOOL\"]}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.role-not-playable"));
    }

    @Test
    void a_sign_in_without_bitbuckets_scopes_asks_to_sign_in_again_and_the_new_one_keeps_jira_working() throws Exception {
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
        // One sign-in for both, at the connection's own address: what it had and Bitbucket's reads, never a write.
        String url = JsonPath.read(started, "$.signInUrl");
        String scope = UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("scope");
        assertThat(java.net.URLDecoder.decode(scope, StandardCharsets.UTF_8).split(" "))
                .contains("read:jira-work", "read:bitbucket:agent-interface")
                .doesNotContain("write:bitbucket:agent-interface");
        signIn(url);
        String ready = mvc.perform(get("/api/mcps/connections/{id}", (String) JsonPath.read(started, "$.id"))
                        .header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("READY"))
                .andReturn().getResponse().getContentAsString();
        assertThat(ready).contains("listBitbucketRepositories");

        mvc.perform(post("/api/mcps/{id}/repository", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\",\"allowedTools\":"
                                + BITBUCKET_READS + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.view").value("bitbucket"))
                .andExpect(jsonPath("$.name").value("atlassian-mcp-server"));
        // The new sign-in is the connection's own address's, so it still lists what it had.
        mvc.perform(post("/api/mcps/{id}/check", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.works").value(true))
                .andExpect(jsonPath("$.server.tools[?(@.name == 'discover')].allowed").value(Matchers.contains(true)));
        // The new sign-in replaced the old one, so the view reads Bitbucket.
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app", "acme/api")));
    }

    @Test
    void a_connection_reads_no_other_service_and_a_repository_connection_never_signs_it_in_again() throws Exception {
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
        // A connection for the code host carries no sign-in of its own: it never replaces the server's.
        mvc.perform(post("/api/mcps/{id}/credential", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.connection-for-server"));
    }

    @Test
    void a_connection_that_reads_bitbucket_signs_in_again_for_both_and_keeps_reading_it() throws Exception {
        String workspace = workspace("Atlassian again");
        String server = addAtlassian(workspace);
        String ready = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serverId\":\"" + server + "\",\"address\":\"" + atlassian.mcpUrl() + "\"}"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/mcps/{id}/repository", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\",\"allowedTools\":"
                                + BITBUCKET_READS + "}"))
                .andExpect(status().isOk());

        String again = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"serverId\":\"" + server + "\"}"))
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(again, "$.signInUrl");
        if (url != null) {
            String scope = UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("scope");
            assertThat(java.net.URLDecoder.decode(scope, StandardCharsets.UTF_8).split(" "))
                    .contains("read:bitbucket:agent-interface").doesNotContain("write:bitbucket:agent-interface");
            signIn(url);
        }
        String signedIn = mvc.perform(get("/api/mcps/connections/{id}", (String) JsonPath.read(again, "$.id"))
                        .header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("READY"))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/mcps/{id}/credential", server).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + JsonPath.read(signedIn, "$.id") + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools[?(@.name == 'listBitbucketRepositories')].allowed")
                        .value(Matchers.contains(true)))
                .andExpect(jsonPath("$.tools[?(@.name == 'discover')].allowed").value(Matchers.contains(true)));
    }

    @Test
    void another_workspace_can_neither_use_the_connection_nor_the_server() throws Exception {
        String workspace = workspace("Atlassian owner");
        String server = addAtlassian(workspace);
        String ready = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"serverId\":\"" + server + "\",\"address\":\"" + atlassian.mcpUrl() + "\"}"))
                .andReturn().getResponse().getContentAsString();
        String other = workspace("Someone else");
        String otherServer = addAtlassian(other);
        String body = "{\"connectionId\":\"" + JsonPath.read(ready, "$.id") + "\",\"allowedTools\":" + BITBUCKET_READS + "}";

        mvc.perform(post("/api/mcps/{id}/repository", server).header(HEADER, other)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/mcps/{id}/repository", otherServer).header(HEADER, other)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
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
