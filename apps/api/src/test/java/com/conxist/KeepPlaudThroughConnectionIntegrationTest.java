package com.conxist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import java.util.UUID;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Keep Plaud meetings through the workspace's Plaud connection (ADR 0034): a person who connected Plaud in Settings ›
 * Connections picks it, ConXist reads the account with that connection's sign-in, and the source keeps importing
 * through it without a second sign-in or a token of its own.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class KeepPlaudThroughConnectionIntegrationTest {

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
    FakePlaudMcpServer plaud;

    @Autowired
    JdbcClient jdbc;

    @Test
    void a_connected_plaud_account_is_kept_without_signing_in_again() throws Exception {
        String workspace = workspace("Keep through the connection");
        String connection = addPlaud(workspace, "\"get_current_user\",\"list_files\",\"get_note\",\"get_transcript\"");

        mvc.perform(get("/api/recorders/plaud/connected-accounts").header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].connectionId").value(connection))
                .andExpect(jsonPath("$[0].state").value("READY"))
                .andExpect(jsonPath("$[0].accountLabel").value(FakePlaudMcpServer.ACCOUNT_EMAIL))
                .andExpect(jsonPath("$[0].keptBySourceId").doesNotExist())
                .andExpect(jsonPath("$[0].accountKey").doesNotExist());
        String signInId = JsonPath.read(fromConnection(workspace, connection)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SIGNED_IN"))
                .andExpect(jsonPath("$.accountLabel").value(FakePlaudMcpServer.ACCOUNT_EMAIL))
                .andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(get("/api/recorders/plaud/sign-ins/{id}/recordings", signInId).header(HEADER, workspace))
                .andExpect(jsonPath("$.recordings", Matchers.hasSize(5)));

        String sourceId = addSource(workspace);
        mvc.perform(post("/api/sources/{id}/plaud-account", sourceId).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"signInId\":\"" + signInId + "\",\"recordingIds\":[\"of_demo_1\"],"
                                + "\"importNew\":false,\"includeSummaries\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.label").value(FakePlaudMcpServer.ACCOUNT_EMAIL));
        mvc.perform(post("/api/sources/{id}/sync", sourceId).header(HEADER, workspace))
                .andExpect(jsonPath("$.imported").value(1));
        assertThat(jdbc.sql("select connection_id from plaud_account_tokens where source_id = :id"
                        + " and tokens_sealed is null")
                .param("id", UUID.fromString(sourceId)).query(UUID.class).single()).isEqualTo(UUID.fromString(connection));

        // The account is kept now: the list says by which source, and it can't be added twice.
        mvc.perform(get("/api/recorders/plaud/connected-accounts").header(HEADER, workspace))
                .andExpect(jsonPath("$[0].keptBySourceId").value(sourceId));
        fromConnection(workspace, connection)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("plaud.already-kept"));
    }

    @Test
    void a_connection_that_is_not_a_source_or_of_another_workspace_is_not_used() throws Exception {
        String workspace = workspace("Keep not a source");
        String connection = addPlaud(workspace, "\"get_current_user\",\"list_files\"");
        fromConnection(workspace("Someone else's"), connection)
                .andExpect(jsonPath("$.code").value("plaud.connection-signed-out"));

        mvc.perform(put("/api/mcps/{id}/roles", connection).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"TOOL\"]}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/recorders/plaud/connected-accounts").header(HEADER, workspace))
                .andExpect(jsonPath("$", Matchers.hasSize(0)));
        fromConnection(workspace, connection)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("plaud.connection-signed-out"));
    }

    @Test
    void a_kept_source_stops_when_its_connection_is_removed_and_says_so() throws Exception {
        String workspace = workspace("Keep then remove");
        String connection = addPlaud(workspace, "\"get_current_user\",\"list_files\",\"get_note\",\"get_transcript\"");
        String signInId = JsonPath.read(fromConnection(workspace, connection).andReturn().getResponse()
                .getContentAsString(), "$.id");
        String sourceId = addSource(workspace);
        mvc.perform(post("/api/sources/{id}/plaud-account", sourceId).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"signInId\":\"" + signInId + "\",\"recordingIds\":[],"
                                + "\"importNew\":true,\"includeSummaries\":true}"))
                .andExpect(status().isCreated());

        mvc.perform(delete("/api/mcps/{id}", connection).header(HEADER, workspace))
                .andExpect(status().is2xxSuccessful());
        mvc.perform(post("/api/sources/{id}/sync", sourceId).header(HEADER, workspace))
                .andExpect(jsonPath("$.code").value("plaud.signed-out"));
    }

    @Test
    void the_connection_refreshes_its_own_sign_in_and_a_source_signed_out_with_it_signs_in_again_on_its_own()
            throws Exception {
        String workspace = workspace("Keep refresh and sign-out");
        String connection = addPlaud(workspace, "\"get_current_user\",\"list_files\",\"get_note\",\"get_transcript\"");
        String sourceId = keep(workspace, connection);

        // An expired token is refreshed in the connection, which the view and the source share.
        int before = plaud.refreshes.get();
        plaud.expireAccessTokens();
        mvc.perform(post("/api/sources/{id}/sync", sourceId).header(HEADER, workspace))
                .andExpect(status().isOk());
        assertThat(plaud.refreshes.get()).isGreaterThan(before);
        mvc.perform(get("/api/mcps/{id}/plaud/meetings", connection).header(HEADER, workspace))
                .andExpect(status().isOk());

        // Plaud signs ConXist out: the connection says so, and the source pauses.
        plaud.signOutEverywhere();
        mvc.perform(post("/api/sources/{id}/sync", sourceId).header(HEADER, workspace))
                .andExpect(jsonPath("$.code").value("plaud.signed-out"));
        mvc.perform(get("/api/recorders/plaud/connected-accounts").header(HEADER, workspace))
                .andExpect(jsonPath("$[0].state").value("SIGNED_OUT"));

        // Sign in again on Plaud's page: the source gets tokens of its own and keeps importing.
        mvc.perform(post("/api/sources/{id}/plaud-account/sign-in", sourceId).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"signInId\":\"" + signInOnPlaudsPage(workspace) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(jdbc.sql("select count(*) from plaud_account_tokens where source_id = :id"
                        + " and connection_id is null and tokens_sealed is not null")
                .param("id", UUID.fromString(sourceId)).query(Long.class).single()).isEqualTo(1L);
        mvc.perform(post("/api/sources/{id}/sync", sourceId).header(HEADER, workspace))
                .andExpect(status().isOk());
    }

    private String keep(String workspace, String connection) throws Exception {
        String signInId = JsonPath.read(fromConnection(workspace, connection).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
        String sourceId = addSource(workspace);
        mvc.perform(post("/api/sources/{id}/plaud-account", sourceId).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"signInId\":\"" + signInId + "\",\"recordingIds\":[],"
                                + "\"importNew\":true,\"includeSummaries\":true}"))
                .andExpect(status().isCreated());
        return sourceId;
    }

    /** The meeting recorder's own sign-in on Plaud's page, which approves at once. */
    private String signInOnPlaudsPage(String workspace) throws Exception {
        String started = mvc.perform(post("/api/recorders/plaud/sign-ins").header(HEADER, workspace))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        HttpResponse<Void> page = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create(JsonPath.read(started, "$.authorizationUrl"))).build(), HttpResponse.BodyHandlers.discarding());
        URI back = URI.create(page.headers().firstValue("Location").orElseThrow());
        mvc.perform(get(back.getPath() + "?" + back.getRawQuery())).andExpect(status().isOk());
        return JsonPath.read(started, "$.signInId");
    }

    private ResultActions fromConnection(String workspace, String connection) throws Exception {
        return mvc.perform(post("/api/recorders/plaud/sign-ins/from-connection")
                .header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectionId\":\"" + connection + "\"}"));
    }

    private String addSource(String workspace) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/sources").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"PLAUD\",\"name\":\"My meetings\",\"accountLabel\":\""
                                + FakePlaudMcpServer.ACCOUNT_EMAIL + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private String addPlaud(String workspace, String allowed) throws Exception {
        String started = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"address\":\"" + plaud.mcpUrl() + "\"}"))
                .andReturn().getResponse().getContentAsString();
        signIn(JsonPath.read(started, "$.signInUrl"));
        String connection = JsonPath.read(started, "$.id");
        mvc.perform(get("/api/mcps/connections/{id}", connection).header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("READY"));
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

    private String workspace(String name) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }
}
