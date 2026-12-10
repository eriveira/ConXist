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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.connectors.application.IntegrationRepository;
import com.conxist.connectors.domain.ApiAuth;
import com.conxist.connectors.domain.Integration;
import com.conxist.testing.FakeMcpServers;
import com.conxist.testing.FakePlaudConfiguration;
import com.conxist.testing.FakePlaudMcpServer;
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
 * Supported sources end to end (ADR 0030): only the servers in ConXist's list can be added, and Plaud's view reads a
 * person's meetings live from the fake Plaud MCP server, through the tools the workspace allowed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class SupportedSourcesIntegrationTest {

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
    FakeMcpServers fakes;

    @Autowired
    FakePlaudMcpServer plaud;

    @Autowired
    IntegrationRepository integrations;

    @Test
    void only_servers_in_the_list_can_be_added_and_no_api_by_its_address() throws Exception {
        String workspace = workspace("Supported only");
        mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andExpect(jsonPath("$.ownServers").value(false))
                .andExpect(jsonPath("$.servers[*].id").value(Matchers.contains("plaud", "github",
                        "bitbucket")))
                .andExpect(jsonPath("$.servers[0].id").value("plaud"))
                .andExpect(jsonPath("$.servers[0].group").value("SOURCES"))
                .andExpect(jsonPath("$.servers[0].address").value(plaud.mcpUrl().toString()))
                .andExpect(jsonPath("$.servers[0].serverId").doesNotExist());

        connect(workspace, fakes.open().mcpUrl().toString()).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.not-supported"));
        mvc.perform(post("/api/integrations").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Any API\",\"address\":\"https://api.example.com\",\"auth\":\"NONE\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("integration.not-supported"));
    }

    @Test
    void an_api_added_before_the_list_keeps_its_address() throws Exception {
        String workspace = workspace("Kept address");
        Instant now = Instant.now();
        Integration before = new Integration(UUID.randomUUID(), UUID.fromString(workspace), "Old API",
                URI.create("https://api.example.com"), ApiAuth.NONE, null, null, null, Integration.Status.WORKS, null,
                null, null, List.of(), now, now);
        integrations.insert(before, null);

        mvc.perform(put("/api/integrations/{id}", before.id()).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Old API\",\"address\":\"https://elsewhere.example.com\",\"auth\":\"NONE\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("integration.not-supported"));
    }

    @Test
    void plauds_view_shows_meetings_notes_and_transcripts_through_the_allowed_tools() throws Exception {
        String workspace = workspace("Plaud view");
        String server = addPlaud(workspace, "\"list_files\",\"get_note\",\"get_transcript\"");

        mvc.perform(get("/api/mcps").header(HEADER, workspace))
                .andExpect(jsonPath("$[0].view").value("plaud"))
                .andExpect(jsonPath("$[0].name").value("Plaud"));
        mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andExpect(jsonPath("$.servers[0].serverId").value(server));

        mvc.perform(get("/api/mcps/{id}/plaud/meetings", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.meetings.length()").value(5))
                .andExpect(jsonPath("$.meetings[0].title").value("Stand-up"))
                .andExpect(jsonPath("$.meetings[1].id").value("of_demo_1"))
                .andExpect(jsonPath("$.meetings[1].durationMillis").value(60_000))
                .andExpect(jsonPath("$.more").value(false));

        mvc.perform(get("/api/mcps/{id}/plaud/meetings/of_demo_1/notes", server).header(HEADER, workspace))
                .andExpect(jsonPath("$[0].title").value("Summary"))
                .andExpect(jsonPath("$[0].text").value(Matchers.containsString("ship Sign in with Plaud first")));
        mvc.perform(get("/api/mcps/{id}/plaud/meetings/of_demo_3/notes", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.length()").value(0));

        mvc.perform(get("/api/mcps/{id}/plaud/meetings/of_demo_1/transcript", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.ready").value(true))
                .andExpect(jsonPath("$.lines[0].speaker").value("Alex"))
                .andExpect(jsonPath("$.lines[0].text").value("Let's ship sign-in first."))
                .andExpect(jsonPath("$.lines[1].startMillis").value(5_000))
                .andExpect(jsonPath("$.next").doesNotExist());
        mvc.perform(get("/api/mcps/{id}/plaud/meetings/of_demo_5/transcript", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.ready").value(false));

        mvc.perform(get("/api/mcps/{id}/plaud/meetings/..%2Fx/notes", server).header(HEADER, workspace))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/mcps/{id}/plaud/meetings", server).header(HEADER, workspace("Someone else")))
                .andExpect(status().isNotFound());
    }

    @Test
    void a_tool_the_workspace_did_not_allow_is_never_called() throws Exception {
        String workspace = workspace("Plaud partly allowed");
        String server = addPlaud(workspace, "\"list_files\"");
        mvc.perform(get("/api/mcps/{id}/plaud/meetings/of_demo_1/transcript", server).header(HEADER, workspace))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("plaud.tool-not-allowed"));

        mvc.perform(put("/api/mcps/{id}", server).header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Plaud\",\"allowedTools\":[]}")).andExpect(status().isOk());
        mvc.perform(get("/api/mcps/{id}/plaud/meetings", server).header(HEADER, workspace))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("plaud.tool-not-allowed"));
    }

    @Test
    void a_connection_plays_the_roles_a_person_gives_it() throws Exception {
        String workspace = workspace("Plaud roles");
        String server = addPlaud(workspace, "\"list_files\",\"get_note\",\"get_transcript\"");
        mvc.perform(get("/api/mcps/{id}", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.roles").value(Matchers.contains("SOURCE")))
                .andExpect(jsonPath("$.playable").value(Matchers.contains("SOURCE", "TOOL")));

        // A source only: agents can't pick its tools.
        String agent = JsonPath.read(mvc.perform(post("/api/agents").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Note taker\"}"))
                .andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(put("/api/agents/{id}/draft", agent).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content(draft(1, server)))
                .andExpect(jsonPath("$.problems[0]").value("mcp-tool-unavailable"));

        roles(workspace, server, "").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.role-required"));
        roles(workspace, server, "\"STORAGE\"").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.role-not-playable"));
        roles(workspace, server, "\"TOOL\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.roles").value(Matchers.contains("TOOL")));
        mvc.perform(get("/api/mcps/{id}/plaud/meetings", server).header(HEADER, workspace))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("plaud.not-a-source"));

        roles(workspace, server, "\"TOOL\",\"SOURCE\"").andExpect(status().isOk())
                .andExpect(jsonPath("$.roles").value(Matchers.contains("SOURCE", "TOOL")));
        mvc.perform(get("/api/mcps/{id}/plaud/meetings", server).header(HEADER, workspace))
                .andExpect(status().isOk());
        mvc.perform(put("/api/agents/{id}/draft", agent).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content(draft(2, server)))
                .andExpect(jsonPath("$.problems").isEmpty());

        // While an agent uses its tools, it stays a tool.
        roles(workspace, server, "\"SOURCE\"").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("mcp.tool-role-in-use"))
                .andExpect(jsonPath("$.detail").value(Matchers.containsString("Note taker")));
        roles(workspace("Someone else's"), server, "\"SOURCE\"").andExpect(status().isNotFound());
    }

    private ResultActions roles(String workspace, String server, String roles) throws Exception {
        return mvc.perform(put("/api/mcps/{id}/roles", server).header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[" + roles + "]}"));
    }

    @Test
    void plaud_signs_in_on_its_own_page_and_never_takes_a_token() throws Exception {
        String workspace = workspace("Signs in only");
        connect(workspace, plaud.mcpUrl().toString())
                .andExpect(jsonPath("$.status").value("SIGNING_IN"))
                .andExpect(jsonPath("$.takesTokens").value(false));
        mvc.perform(post("/api/mcps/connections").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"address\":\"" + plaud.mcpUrl() + "\",\"token\":\"pasted-token\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.token-not-taken"));
    }

    private static String draft(int revision, String server) {
        return """
                {"revision":%d,"draft":{"name":"Note taker","purpose":"","instructions":"List the meetings.",
                "skills":[],"tools":[],"mcpTools":[{"serverId":"%s","tool":"list_files"}],
                "model":{"provider":"anthropic","model":"claude-sonnet-5-5","effort":"MEDIUM"}}}
                """.formatted(revision, server);
    }

    private String addPlaud(String workspace, String allowed) throws Exception {
        String started = connect(workspace, plaud.mcpUrl().toString())
                .andExpect(jsonPath("$.status").value("SIGNING_IN"))
                .andReturn().getResponse().getContentAsString();
        signIn(JsonPath.read(started, "$.signInUrl"));
        String connection = JsonPath.read(started, "$.id");
        mvc.perform(get("/api/mcps/connections/{id}", connection).header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.suggestedName").value("Plaud"));
        return JsonPath.read(mvc.perform(post("/api/mcps").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + connection + "\",\"name\":\"Plaud\",\"allowedTools\":["
                                + allowed + "]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** Plaud's sign-in page approves at once; this follows it back to ConXist's callback. */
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

    private ResultActions connect(String workspace, String address) throws Exception {
        return mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content("{\"address\":\"" + address + "\"}"));
    }

    private String workspace(String name) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }
}
