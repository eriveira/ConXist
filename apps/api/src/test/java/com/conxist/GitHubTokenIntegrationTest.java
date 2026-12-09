package com.conxist;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import com.conxist.testing.FakeGitHubServer;
import com.conxist.testing.FakePlaudConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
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

/**
 * GitHub without ConXist's own GitHub App (ADR 0060): it is still listed, connecting asks for a token, only a pasted
 * fine-grained token GitHub accepts connects, the view lists only the repositories the token was given, and a token
 * GitHub stops taking asks for a new one.
 */
@SpringBootTest(properties = "conxist.testing.github-app=false")
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class GitHubTokenIntegrationTest {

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
    void github_is_listed_and_asks_for_a_token() throws Exception {
        String workspace = workspace("GitHub token asked");
        mvc.perform(get("/api/mcps/supported").header(HEADER, workspace))
                .andExpect(jsonPath("$.servers[?(@.id == 'github')].group").value(Matchers.contains("REPOSITORIES")));
        connect(workspace, null).andExpect(jsonPath("$.status").value("TOKEN_NEEDED"));
    }

    @Test
    void only_a_fine_grained_token_is_taken_and_github_must_accept_it() throws Exception {
        String workspace = workspace("GitHub token refused");
        // A classic or OAuth token reaches every repository its owner can: never kept.
        connect(workspace, "ghp_" + "classic0123456789")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.token-kind"));
        connect(workspace, "gho_" + "oauth0123456789")
                .andExpect(jsonPath("$.code").value("mcp.token-kind"));
        connect(workspace, "github_pat_not_a_good_token")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("mcp.token-refused"));
    }

    @Test
    void the_view_pages_through_the_tokens_repositories_up_to_500() throws Exception {
        String workspace = workspace("GitHub token pages");
        String server = addWithToken(workspace);
        github.giveTokenMoreRepositories(149);
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.repositories.length()").value(150));
        github.giveTokenMoreRepositories(700);
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.repositories.length()").value(500));
    }

    @Test
    void a_token_github_no_longer_takes_asks_for_a_new_one() throws Exception {
        String workspace = workspace("GitHub token revoked");
        String server = addWithToken(workspace);
        github.revokePastedTokens(true);
        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/mcps/{id}", server).header(HEADER, workspace))
                .andExpect(jsonPath("$.status").value("SIGN_IN_NEEDED"));
        github.revokePastedTokens(false);
        connect(workspace, null, server).andExpect(jsonPath("$.status").value("TOKEN_NEEDED"));
    }

    @Test
    void a_pasted_token_reads_only_the_repositories_it_was_given() throws Exception {
        String workspace = workspace("GitHub token view");
        String server = addWithToken(workspace);

        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app")))
                .andExpect(jsonPath("$.chooseAddress").value(github.base() + "/settings/personal-access-tokens"));
        mvc.perform(get("/api/mcps/{id}/repo/branches", server).header(HEADER, workspace).param("repo", "acme/web-app"))
                .andExpect(jsonPath("$").value(Matchers.contains("main", "release/4.2")));
    }

    @AfterEach
    void reset() {
        github.giveTokenMoreRepositories(0);
        github.revokePastedTokens(false);
    }

    private String addWithToken(String workspace) throws Exception {
        String started = connect(workspace, FakeGitHubServer.TOKEN + "_abc123")
                .andExpect(jsonPath("$.status").value("READY"))
                .andReturn().getResponse().getContentAsString();
        String connection = JsonPath.read(started, "$.id");
        return JsonPath.read(mvc.perform(post("/api/mcps").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + connection + "\",\"name\":\"GitHub\",\"allowedTools\":["
                                + "\"get_file_contents\",\"list_branches\",\"list_commits\"]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions connect(String workspace, String token) throws Exception {
        return connect(workspace, token, null);
    }

    private ResultActions connect(String workspace, String token, String serverId) throws Exception {
        String start = serverId == null ? "\"address\":\"" + github.mcpUrl() + "\"" : "\"serverId\":\"" + serverId + "\"";
        String body = token == null ? "{" + start + "}" : "{" + start + ",\"token\":\"" + token + "\"}";
        return mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String workspace(String name) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }
}
