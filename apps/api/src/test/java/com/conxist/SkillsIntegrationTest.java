package com.conxist;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.util.Map;
import com.conxist.testing.FakePlaudConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** Skills against a real PostgreSQL: import, follow from an agent, the person's language, workspaces apart. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class SkillsIntegrationTest {

    private static final String HEADER = WorkspaceHeaderConfiguration.HEADER;
    private static final String SKILL_MD = """
            ---
            name: release-notes
            description: When writing release notes from merged work.
            ---
            # Release notes

            Read the meeting with get_transcript. Group changes by New, Improved and Fixed.
            """;

    @TempDir
    static Path uploads;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("conxist.capture.storage-root", () -> uploads.toString());
    }

    @Autowired
    MockMvc mvc;

    @Test
    void an_imported_skill_is_followed_as_it_is_saved_now() throws Exception {
        String workspace = workspace("Skills");
        String imported = mvc.perform(post("/api/skills/import").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content(json("markdown", SKILL_MD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.source").value("IMPORTED"))
                .andExpect(jsonPath("$.definition.name").value("Release notes"))
                .andExpect(jsonPath("$.definition.needs").doesNotExist())
                .andExpect(jsonPath("$.problems").isEmpty())
                .andReturn().getResponse().getContentAsString();
        String skillId = JsonPath.read(imported, "$.id");

        String agent = mvc.perform(post("/api/agents").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Notes\"}"))
                .andReturn().getResponse().getContentAsString();
        String agentId = JsonPath.read(agent, "$.id");
        mvc.perform(put("/api/agents/{id}", agentId).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentDefinition(1, "[\"" + skillId + "\"]", "[]")))
                .andExpect(jsonPath("$.skills[0].name").value("Release notes"))
                .andExpect(jsonPath("$.skills[0].ready").value(true))
                .andExpect(jsonPath("$.problems").isEmpty());

        mvc.perform(put("/api/skills/{id}", skillId).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"revision":1,"definition":{"name":"Release notes, short","description":"When writing notes.",
                                "instructions":"Group by New and Fixed."}}"""))
                .andExpect(jsonPath("$.revision").value(2));
        mvc.perform(get("/api/agents/{id}", agentId).header(HEADER, workspace))
                .andExpect(jsonPath("$.skills[0].name").value("Release notes, short"));
        mvc.perform(get("/api/agents").header(HEADER, workspace))
                .andExpect(jsonPath("$[0].skills[0]").value(skillId));
        mvc.perform(get("/api/skills").header(HEADER, workspace))
                .andExpect(jsonPath("$[0].ready").value(true));
    }

    @Test
    void a_new_workspace_has_no_skills() throws Exception {
        mvc.perform(get("/api/skills").header(HEADER, workspace("Fresh")))
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void a_skill_of_one_workspace_is_out_of_reach_from_another() throws Exception {
        String owner = workspace("Owner of skills");
        String other = workspace("Someone else's skills");
        String created = mvc.perform(post("/api/skills/import").header(HEADER, owner)
                        .contentType(MediaType.APPLICATION_JSON).content(json("markdown", SKILL_MD)))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        String[][] attempts = {
                {"GET", "/api/skills/{id}", null},
                {"PUT", "/api/skills/{id}", "{\"revision\":1,\"definition\":{\"name\":\"Taken over\"}}"},
                {"POST", "/api/skills/{id}/archive", "{\"revision\":1}"},
                {"POST", "/api/skills/{id}/unarchive", "{\"revision\":1}"}};
        for (String[] attempt : attempts) {
            var request = request(HttpMethod.valueOf(attempt[0]), attempt[1], id).header(HEADER, other);
            if (attempt[2] != null) {
                request.contentType(MediaType.APPLICATION_JSON).content(attempt[2]);
            }
            mvc.perform(request)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("skill.not-found"));
        }

        mvc.perform(get("/api/skills").header(HEADER, other))
                .andExpect(jsonPath("$").isEmpty());

        String agent = mvc.perform(post("/api/agents").header(HEADER, other)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Borrower\"}"))
                .andReturn().getResponse().getContentAsString();
        String agentId = JsonPath.read(agent, "$.id");
        mvc.perform(put("/api/agents/{id}", agentId).header(HEADER, other)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentDefinition(1, "[\"" + id + "\"]", "[\"GET_TRANSCRIPT\"]")))
                .andExpect(jsonPath("$.skills").isEmpty())
                .andExpect(jsonPath("$.problems[0]").value("skill-missing"));
        mvc.perform(get("/api/agents").header(HEADER, owner)).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/skills/{id}", id).header(HEADER, owner))
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.definition.name").value("Release notes"));
    }

    @Test
    void a_skill_an_agent_follows_is_kept_until_the_agent_is_gone_then_both_are_deleted()
            throws Exception {
        String workspace = workspace("Deleting");
        String other = workspace("Not the owner");
        String skillId = JsonPath.read(mvc.perform(post("/api/skills/import").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content(json("markdown", SKILL_MD)))
                .andReturn().getResponse().getContentAsString(), "$.id");
        String agentId = JsonPath.read(mvc.perform(post("/api/agents").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Notes\"}"))
                .andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(put("/api/agents/{id}", agentId).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(agentDefinition(1, "[\"" + skillId + "\"]", "[\"GET_TRANSCRIPT\"]")))
                .andExpect(jsonPath("$.revision").value(2));

        mvc.perform(get("/api/skills/{id}/uses", skillId).header(HEADER, workspace))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].kind").value("AGENT"))
                .andExpect(jsonPath("$[0].id").value(agentId))
                .andExpect(jsonPath("$[0].where").doesNotExist());
        mvc.perform(delete("/api/skills/{id}", skillId).param("revision", "1").header(HEADER, workspace))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("skill.in-use"));

        mvc.perform(delete("/api/agents/{id}", agentId).param("revision", "2").header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/agents/{id}", agentId).param("revision", "1").header(HEADER, workspace))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("agent.changed"));
        mvc.perform(get("/api/agents/{id}/uses", agentId).header(HEADER, workspace))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete("/api/agents/{id}", agentId).param("revision", "2").header(HEADER, workspace))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/agents/{id}", agentId).header(HEADER, workspace))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/skills/{id}/uses", skillId).header(HEADER, workspace))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete("/api/skills/{id}", skillId).param("revision", "1").header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/skills/{id}", skillId).param("revision", "1").header(HEADER, workspace))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/skills/{id}", skillId).header(HEADER, workspace))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/skills").header(HEADER, workspace))
                .andExpect(jsonPath("$").isEmpty());
    }

    private static String agentDefinition(int revision, String skills, String tools) {
        return """
                {"revision":%d,"definition":{"name":"Agent","purpose":"","instructions":"Write the notes.",
                "skills":%s,"tools":%s,"model":{"provider":"anthropic","model":"claude-haiku-5-5","effort":"LOW"}}}
                """.formatted(revision, skills, tools);
    }

    private static String json(String key, String value) {
        return JsonMapper.builder().build().writeValueAsString(Map.of(key, value));
    }

    private String workspace(String name) throws Exception {
        String body = mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
