package com.conxist;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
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

/** Flows against a real PostgreSQL: create, save the drawing, refused lines, agents in use, each workspace apart. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class FlowsIntegrationTest {

    private static final String HEADER = WorkspaceHeaderConfiguration.HEADER;

    @TempDir
    static Path uploads;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("conxist.capture.storage-root", () -> uploads.toString());
    }

    @Autowired
    MockMvc mvc;

    @Test
    void a_flow_is_drawn_saved_and_keeps_its_agents_from_being_deleted() throws Exception {
        String workspace = workspace("Flows");
        String agent = JsonPath.read(mvc.perform(post("/api/agents").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Summarizer\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        String flow = JsonPath.read(mvc.perform(post("/api/flows").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Product meetings\",\"description\":\"Meetings to requirements\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.problems[0].code").value("source-missing"))
                .andReturn().getResponse().getContentAsString(), "$.id");

        mvc.perform(put("/api/flows/{id}", flow).header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content(save(1, agent, "{\"from\":\"start\",\"to\":\"agent\"},{\"from\":\"agent\",\"to\":\"save\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.draft.runs.on").value("SCHEDULE"))
                .andExpect(jsonPath("$.draft.runs.until").value("2027-03-31"))
                .andExpect(jsonPath("$.draft.boxes[0].source.folder").value("inbox/"))
                .andExpect(jsonPath("$.draft.boxes[2].save.folder").value("requirements/"))
                // Agents can't read "inbox/" (it was never turned on), and the agent was never published.
                .andExpect(jsonPath("$.problems[0].code").value("source-unavailable"))
                .andExpect(jsonPath("$.problems[0].boxId").value("start"))
                .andExpect(jsonPath("$.problems[1].code").value("agent-unavailable"))
                .andExpect(jsonPath("$.problems[1].boxId").value("agent"));

        mvc.perform(put("/api/flows/{id}", flow).header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content(save(2, agent, "{\"from\":\"start\",\"to\":\"save\"}")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("flow.line.source-to-save"));
        mvc.perform(put("/api/flows/{id}", flow).header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content(save(1, agent, "")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("flow.changed"));

        mvc.perform(get("/api/agents/{id}/uses", agent).header(HEADER, workspace))
                .andExpect(jsonPath("$[0].kind").value("FLOW"))
                .andExpect(jsonPath("$[0].name").value("Product meetings"));
        mvc.perform(delete("/api/agents/{id}", agent).header(HEADER, workspace).param("revision", "1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("agent.in-use"));
        mvc.perform(get("/api/flows").header(HEADER, workspace))
                .andExpect(jsonPath("$[0].runs").value("SCHEDULE"))
                .andExpect(jsonPath("$[0].sources").value(1))
                .andExpect(jsonPath("$[0].agents").value(1));
        String other = workspace("Other");
        mvc.perform(get("/api/flows/{id}", flow).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/flows/{id}", flow).header(HEADER, other).contentType(MediaType.APPLICATION_JSON)
                        .content(save(2, agent, "")))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/flows/{id}", flow).header(HEADER, other).param("revision", "2"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/flows").header(HEADER, other))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get("/api/flows/{id}", flow).header(HEADER, workspace))
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.name").value("Product meetings"));

        mvc.perform(delete("/api/flows/{id}", flow).header(HEADER, workspace).param("revision", "2"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/agents/{id}/uses", agent).header(HEADER, workspace))
                .andExpect(jsonPath("$").isEmpty());
    }

    private static String save(int revision, String agent, String lines) {
        return """
                {"revision":%d,"name":"Product meetings","description":"","draft":{"runs":{"on":"SCHEDULE",
                 "schedule":{"repeats":"WEEKDAYS","at":"09:00"},"until":"2027-03-31"},"boxes":[
                {"id":"start","kind":"SOURCE","x":20,"y":100,"source":{"folder":"inbox"}},
                {"id":"agent","kind":"AGENT","x":260,"y":100,"agent":{"agentId":"%s","version":1}},
                {"id":"save","kind":"SAVE","x":500,"y":100,"save":{"folder":"requirements","fileName":"{date}.md"}}],
                "lines":[%s]}}
                """.formatted(revision, agent, lines);
    }

    private String workspace(String name) throws Exception {
        String body = mvc.perform(post("/api/workspaces").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
