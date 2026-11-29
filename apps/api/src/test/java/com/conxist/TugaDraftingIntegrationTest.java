package com.conxist;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import com.conxist.runs.domain.SuggestedRules;
import com.conxist.testing.FakeClaudeServer;
import com.conxist.testing.FakePlaudConfiguration;
import com.jayway.jsonpath.JsonPath;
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

/** Tuga drafting end to end (ADR 0029): a real PostgreSQL, the real Claude adapter, and a fake Anthropic API. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class TugaDraftingIntegrationTest {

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
    FakeClaudeServer claude;

    @Test
    void tuga_drafts_an_agent_from_the_workspaces_published_skills_and_creates_nothing() throws Exception {
        String workspace = workspace("Drafting");
        String skillId = publishedSkill(workspace, "Bug triage");
        String archived = publishedSkill(workspace, "Old triage");
        String revision = mvc.perform(get("/api/skills/{id}", archived).header(HEADER, workspace))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/skills/{id}/archive", archived).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":" + JsonPath.read(revision, "$.revision") + "}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/skills").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Never published\"}")).andExpect(status().isCreated());

        mvc.perform(post("/api/tuga/drafting/agent").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Bug drafter\",\"brief\":\"Turn bugs from meetings into bug reports.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purpose").value("Turns problems people describe in meetings into bug reports."))
                .andExpect(jsonPath("$.skills[0].id").value(skillId))
                .andExpect(jsonPath("$.skills[0].name").value("Bug triage"))
                .andExpect(jsonPath("$.skills[0].version").value(1))
                .andExpect(jsonPath("$.missingSkills[0].name").value("Find duplicate issues"));
        tools.jackson.databind.JsonNode request = claude.requests().getLast();
        org.assertj.core.api.Assertions.assertThat(request.toString()).contains("<writing-guide>")
                .contains("- id " + skillId + ", \\\"Bug triage\\\" v1")
                // Only skills an agent can follow are offered: not archived, and published.
                .doesNotContain("Old triage").doesNotContain("Never published");
        mvc.perform(get("/api/agents").header(HEADER, workspace)).andExpect(jsonPath("$").isEmpty());

        mvc.perform(post("/api/tuga/drafting/skill").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Find duplicate issues\",\"brief\":\"Search for the same bug first.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value(org.hamcrest.Matchers.startsWith("Use before filing")));
        mvc.perform(post("/api/tuga/drafting/skill").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Find duplicate issues\",\"brief\":\" \"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("drafting.brief-required"));
    }

    @Test
    void each_workspace_keeps_its_own_drafting_settings_and_off_means_no_drafts() throws Exception {
        String workspace = workspace("Drafting settings");
        String other = workspace("Other drafting");
        mvc.perform(get("/api/tuga/drafting").header(HEADER, workspace))
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.agentsReady").value(true))
                .andExpect(jsonPath("$.modelPicked").value(false))
                .andExpect(jsonPath("$.guideEdited").value(false))
                .andExpect(jsonPath("$.guide").value(org.hamcrest.Matchers.startsWith("Agents")))
                .andExpect(jsonPath("$.writingRules").value(SuggestedRules.writing()))
                .andExpect(jsonPath("$.writingRulesEdited").value(false))
                .andExpect(jsonPath("$.moreWritingRules.length()").value(SuggestedRules.MORE_WRITING.size()));

        mvc.perform(put("/api/tuga/drafting").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"revision":0,"enabled":true,"provider":"anthropic","model":"claude-opus-5-5",
                                "effort":"HIGH","draftAgents":true,"draftSkills":false,"writingRules":"Be brief.",
                                "guide":"Keep drafts under ten lines."}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.model.model").value("claude-opus-5-5"))
                .andExpect(jsonPath("$.skillsReady").value(false))
                .andExpect(jsonPath("$.guideEdited").value(true))
                .andExpect(jsonPath("$.guideChangedAt").isNotEmpty())
                .andExpect(jsonPath("$.writingRules").value("Be brief."))
                .andExpect(jsonPath("$.writingRulesEdited").value(true));
        mvc.perform(put("/api/tuga/drafting").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":0,\"enabled\":false,\"draftAgents\":true,\"draftSkills\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("drafting.changed"));
        mvc.perform(get("/api/tuga/drafting").header(HEADER, other)).andExpect(jsonPath("$.guideEdited").value(false));
        mvc.perform(post("/api/tuga/drafting/skill").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Triage\",\"brief\":\"Spot bugs.\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("drafting.off"));

        mvc.perform(put("/api/tuga/drafting").header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":1,\"enabled\":true,\"draftAgents\":true,\"draftSkills\":true}"))
                .andExpect(jsonPath("$.modelPicked").value(false))
                .andExpect(jsonPath("$.guideEdited").value(false))
                .andExpect(jsonPath("$.guideChangedAt").doesNotExist())
                .andExpect(jsonPath("$.writingRules").value(SuggestedRules.writing()))
                .andExpect(jsonPath("$.writingRulesEdited").value(false));
    }

    private String publishedSkill(String workspace, String name) throws Exception {
        String created = mvc.perform(post("/api/skills").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");
        int revision = JsonPath.read(created, "$.revision");
        String saved = mvc.perform(put("/api/skills/{id}/draft", id).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":" + revision + ",\"draft\":{"
                                + "\"name\":\"" + name + "\",\"description\":\"Spots bug reports.\","
                                + "\"instructions\":\"Ask for steps.\",\"needs\":[]}}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/skills/{id}/publish", id).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revision\":" + JsonPath.read(saved, "$.revision") + "}"))
                .andExpect(jsonPath("$.publishedVersion").value(1));
        return id;
    }

    private String workspace(String name) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }
}
