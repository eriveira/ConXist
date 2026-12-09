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
 * GitHub without ConXist's own GitHub App (ADR 0060): it is still listed, connecting asks for a token, a pasted
 * fine-grained token connects, and the view lists only the repositories the token was given.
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
    void a_refused_token_does_not_connect() throws Exception {
        connect(workspace("GitHub token refused"), "ghp_not_a_good_token")
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.code").value("mcp.token-refused"));
    }

    @Test
    void a_pasted_token_reads_only_the_repositories_it_was_given() throws Exception {
        String workspace = workspace("GitHub token view");
        String started = connect(workspace, FakeGitHubServer.TOKEN + "_abc123")
                .andExpect(jsonPath("$.status").value("READY"))
                .andReturn().getResponse().getContentAsString();
        String connection = JsonPath.read(started, "$.id");
        String server = JsonPath.read(mvc.perform(post("/api/mcps").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + connection + "\",\"name\":\"GitHub\",\"allowedTools\":["
                                + "\"get_file_contents\",\"list_branches\",\"list_commits\"]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");

        mvc.perform(get("/api/mcps/{id}/repo", server).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositories[*].fullName").value(Matchers.contains("acme/web-app")))
                .andExpect(jsonPath("$.chooseAddress").value(github.base() + "/settings/personal-access-tokens"));
        mvc.perform(get("/api/mcps/{id}/repo/branches", server).header(HEADER, workspace).param("repo", "acme/web-app"))
                .andExpect(jsonPath("$").value(Matchers.contains("main", "release/4.2")));
    }

    private ResultActions connect(String workspace, String token) throws Exception {
        String body = token == null ? "{\"address\":\"" + github.mcpUrl() + "\"}"
                : "{\"address\":\"" + github.mcpUrl() + "\",\"token\":\"" + token + "\"}";
        return mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String workspace(String name) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }
}
