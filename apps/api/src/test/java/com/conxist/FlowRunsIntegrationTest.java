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
import java.util.List;
import java.util.UUID;
import com.conxist.flows.application.FlowRunRepository;
import com.conxist.flows.application.FlowRunner;
import com.conxist.flows.application.RunFlows;
import com.conxist.testing.FakePlaudConfiguration;
import com.conxist.testing.FakePlaudMcpServer;
import com.jayway.jsonpath.JsonPath;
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
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Run now end to end (ADR 0054): a flow reads the newest transcribed recording of a live Plaud connection, runs a
 * published agent on it with the fake Claude, and saves the answer in the workspace's own storage, while the app
 * follows its log. What came from customer data is sealed, and each workspace sees only its own runs. A run waits at a
 * gate for a person (ADR 0059).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, FakePlaudConfiguration.class})
class FlowRunsIntegrationTest {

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

    @Autowired
    FlowRunRepository runs;

    @Autowired
    FlowRunner runner;

    @Autowired
    RunFlows runFlows;

    @Test
    void a_flow_runs_now_on_the_newest_recording_and_its_log_shows_each_step() throws Exception {
        String workspace = workspace("Runs now");
        String connection = addPlaud(workspace);
        String agent = publishedAgent(workspace);
        String flow = flow(workspace, connection, agent);
        // Never published: Run now needs a version, and the draft can be tried.
        mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("flow-run.not-published"));
        mvc.perform(post("/api/flows/{id}/publish", flow).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2,\"note\":\"First\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.liveVersion").value(1))
                .andExpect(jsonPath("$.changed").value(false));
        mvc.perform(get("/api/flows/{id}/versions", flow).header(HEADER, workspace))
                .andExpect(jsonPath("$[0].number").value(1))
                .andExpect(jsonPath("$[0].note").value("First"));
        mvc.perform(get("/api/flows").header(HEADER, workspace))
                .andExpect(jsonPath("$[0].liveVersion").value(1));

        String started = mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.run.status").value("RUNNING"))
                .andExpect(jsonPath("$.run.version").value(1))
                .andExpect(jsonPath("$.labels.agent").value("Summary v1"))
                .andExpect(jsonPath("$.graph.boxes.length()").value(3))
                .andReturn().getResponse().getContentAsString();
        String run = JsonPath.read(started, "$.run.id");

        String ended = waitForEnd(workspace, flow, run);
        assertThat((String) JsonPath.read(ended, "$.run.status")).isEqualTo("DONE");
        assertThat((String) JsonPath.read(ended, "$.run.ranOn")).isEqualTo("Weekly product sync");
        assertThat((List<String>) JsonPath.read(ended, "$.boxes[*].state")).containsOnly("DONE");
        // A source's text stays in Plaud; only the agent's answer is kept.
        mvc.perform(get("/api/flows/{id}/runs/{run}/boxes/src/answer", flow, run).header(HEADER, workspace))
                .andExpect(status().isNotFound());
        List<String> kinds = JsonPath.read(ended, "$.events[*].kind");
        assertThat(kinds).startsWith("RUN_STARTED").endsWith("RUN_ENDED").contains("SOURCE_READ", "BOX_STARTED",
                "FILE_SAVED", "BOX_DONE");
        int last = ((List<Integer>) JsonPath.read(ended, "$.events[*].seq")).getLast();
        mvc.perform(get("/api/flows/{id}/runs/{run}", flow, run).header(HEADER, workspace).param("after",
                        String.valueOf(last)))
                .andExpect(jsonPath("$.events").isEmpty());

        mvc.perform(get("/api/flows/{id}/runs/{run}/boxes/agent/answer", flow, run).header(HEADER, workspace))
                .andExpect(jsonPath("$.text").value("A short answer from the fake model."));
        mvc.perform(get("/api/storage/files").header(HEADER, workspace).param("path", "summaries/"))
                .andExpect(jsonPath("$.files[0].name").value(org.hamcrest.Matchers.endsWith(" Weekly product sync.md")));
        mvc.perform(get("/api/flows/{id}/runs", flow).header(HEADER, workspace))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("DONE"))
                .andExpect(jsonPath("$[0].done").value(3));

        // Sealed at rest: neither the answer nor the title is in the database as text.
        byte[] answer = jdbc.sql("select answer from flow_box_runs where run_id = :id and box_id = 'agent'")
                .param("id", UUID.fromString(run)).query(byte[].class).single();
        byte[] ranOn = jdbc.sql("select ran_on from flow_runs where id = :id")
                .param("id", UUID.fromString(run)).query(byte[].class).single();
        assertThat(new String(answer, StandardCharsets.ISO_8859_1)).doesNotContain("short answer");
        assertThat(new String(ranOn, StandardCharsets.ISO_8859_1)).doesNotContain("Weekly");

        // ConXist restarts while the agent box runs: a person continues, and the agent reads the same recording again.
        mvc.perform(post("/api/flows/{id}/runs/{run}/continue", flow, run).header(HEADER, workspace))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("flow-run.not-cut-short"));
        jdbc.sql("update flow_runs set status = 'RUNNING', ended_at = null where id = :id")
                .param("id", UUID.fromString(run)).update();
        jdbc.sql("update flow_box_runs set state = 'RUNNING', answer = null where run_id = :id and box_id = 'agent'")
                .param("id", UUID.fromString(run)).update();
        jdbc.sql("update flow_box_runs set state = 'WAITING' where run_id = :id and box_id = 'save'")
                .param("id", UUID.fromString(run)).update();
        jdbc.sql("delete from flow_run_events where run_id = :id and kind in ('FILE_SAVED', 'RUN_ENDED')")
                .param("id", UUID.fromString(run)).update();
        assertThat(runner.markCutShort()).isEqualTo(1);
        mvc.perform(get("/api/flows/{id}/runs/{run}", flow, run).header(HEADER, workspace))
                .andExpect(jsonPath("$.run.status").value("STOPPED"));
        mvc.perform(post("/api/flows/{id}/runs/{run}/continue", flow, run).header(HEADER, workspace))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.run.status").value("RUNNING"));
        String continued = waitForEnd(workspace, flow, run);
        assertThat((String) JsonPath.read(continued, "$.run.status")).isEqualTo("DONE");
        assertThat((List<String>) JsonPath.read(continued, "$.events[*].kind")).contains("RUN_CUT_SHORT",
                "RUN_CONTINUED").endsWith("RUN_ENDED");
        mvc.perform(get("/api/flows/{id}/runs/{run}/boxes/agent/answer", flow, run).header(HEADER, workspace))
                .andExpect(jsonPath("$.text").value("A short answer from the fake model."));

        String other = workspace("Someone else");
        mvc.perform(post("/api/flows/{id}/runs/{run}/continue", flow, run).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/flows/{id}/runs/{run}", flow, run).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/flows/{id}/runs/{run}/boxes/agent/answer", flow, run).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/flows/{id}/runs", flow).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/flows/{id}/runs/{run}/stop", flow, run).header(HEADER, other))
                .andExpect(status().isNotFound());
        // Another workspace can't publish, list, read or restore this flow's versions, nor run its draft.
        mvc.perform(post("/api/flows/{id}/publish", flow).header(HEADER, other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2,\"note\":\"\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/flows/{id}/versions", flow).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/flows/{id}/versions/1", flow).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/flows/{id}/versions/1/restore", flow).header(HEADER, other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, other).param("draft", "true"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/flows/{id}", flow).header(HEADER, workspace))
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.liveVersion").value(1));
        mvc.perform(post("/api/flows/{id}/runs/{run}/stop", flow, run).header(HEADER, workspace))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("flow-run.not-running"));
    }

    @Test
    void run_now_runs_the_live_version_and_its_menu_runs_the_draft() throws Exception {
        String workspace = workspace("Versions");
        String connection = addPlaud(workspace);
        String agent = publishedAgent(workspace);
        String flow = flow(workspace, connection, agent);
        mvc.perform(post("/api/flows/{id}/publish", flow).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2,\"note\":\"%s\"}"
                                .formatted("x".repeat(201))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("flow.version-note-too-long"));
        mvc.perform(post("/api/flows/{id}/publish", flow).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2,\"note\":\"\"}"))
                .andExpect(jsonPath("$.liveVersion").value(1));
        // The draft now saves into another folder; v1 still saves into summaries/.
        mvc.perform(put("/api/flows/{id}", flow).header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"revision":2,"name":"Product meetings","description":"","draft":{"runs":{"on":"BY_HAND"},
                                "boxes":[
                                {"id":"src","kind":"SOURCE","x":20,"y":100,"source":{"connectionId":"%s"}},
                                {"id":"agent","kind":"AGENT","x":260,"y":100,"agent":{"agentId":"%s","version":1}},
                                {"id":"save","kind":"SAVE","x":500,"y":100,"save":{"folder":"drafts"}}],
                                "lines":[{"from":"src","to":"agent"},{"from":"agent","to":"save"}]}}
                                """.formatted(connection, agent)))
                .andExpect(jsonPath("$.changed").value(true));

        String live = mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.run.version").value(1))
                .andExpect(jsonPath("$.graph.boxes[2].save.folder").value("summaries/"))
                .andReturn().getResponse().getContentAsString();
        waitForEnd(workspace, flow, JsonPath.read(live, "$.run.id"));
        String draft = mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace).param("draft", "true"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.run.version").doesNotExist())
                .andExpect(jsonPath("$.graph.boxes[2].save.folder").value("drafts/"))
                .andReturn().getResponse().getContentAsString();
        waitForEnd(workspace, flow, JsonPath.read(draft, "$.run.id"));
        mvc.perform(get("/api/flows/{id}/versions", flow).header(HEADER, workspace))
                .andExpect(jsonPath("$[0].runs").value(1));

        // What v1 runs is gone: the refusal says it is the live version, which the page doesn't list.
        int agentRevision = JsonPath.read(mvc.perform(get("/api/agents/{id}", agent).header(HEADER, workspace))
                .andReturn().getResponse().getContentAsString(), "$.revision");
        mvc.perform(post("/api/agents/{id}/archive", agent).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":" + agentRevision + "}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("flow-run.live-needs-attention"));
        mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace).param("draft", "true"))
                .andExpect(jsonPath("$.code").value("flow-run.needs-attention"));
    }

    @Test
    void a_flow_that_needs_attention_does_not_run_and_a_run_cut_short_by_a_restart_is_stopped() throws Exception {
        String workspace = workspace("Not ready");
        String flow = JsonPath.read(mvc.perform(post("/api/flows").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Empty\",\"description\":\"\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace).param("draft", "true"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("flow-run.empty"));
        mvc.perform(get("/api/flows/{id}/versions/1", flow).header(HEADER, workspace))
                .andExpect(status().isNotFound());

        UUID runId = UUID.randomUUID();
        jdbc.sql("""
                insert into flow_runs (id, workspace_id, flow_id, status, started_by, started_at, graph, labels)
                values (:id, :workspace, :flow, 'RUNNING', 'BY_HAND', now(), '{"v":2,"boxes":[],"lines":[]}', '{}')
                """).param("id", runId).param("workspace", UUID.fromString(workspace))
                .param("flow", UUID.fromString(flow)).update();
        assertThat(runner.markCutShort()).isEqualTo(1);
        mvc.perform(get("/api/flows/{id}/runs/{run}", flow, runId).header(HEADER, workspace))
                .andExpect(jsonPath("$.run.status").value("STOPPED"));
    }

    @Test
    void a_run_waits_at_a_gate_until_a_person_approves_it_and_stops_when_rejected_or_not_answered() throws Exception {
        String workspace = workspace("Gates");
        String connection = addPlaud(workspace);
        String agent = publishedAgent(workspace);
        String flow = flow(workspace, connection, agent);
        mvc.perform(put("/api/flows/{id}", flow).header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"revision":2,"name":"Product meetings","description":"","draft":{"runs":{"on":"BY_HAND"},
                                "boxes":[
                                {"id":"src","kind":"SOURCE","x":20,"y":100,"source":{"connectionId":"%s"}},
                                {"id":"agent","kind":"AGENT","x":260,"y":100,"agent":{"agentId":"%s","version":1}},
                                {"id":"gate","kind":"GATE","x":500,"y":100,
                                 "gate":{"name":"Check the summary","lookFor":"Wrong names","waitHours":48}},
                                {"id":"save","kind":"SAVE","x":740,"y":100,"save":{"folder":"summaries"}}],
                                "lines":[{"from":"src","to":"agent"},{"from":"agent","to":"gate"},
                                {"from":"gate","to":"save"}]}}
                                """.formatted(connection, agent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.problems").isEmpty());

        String run = draftRun(workspace, flow);
        String waiting = waitForEnd(workspace, flow, run);
        assertThat((String) JsonPath.read(waiting, "$.run.status")).isEqualTo("WAITING");
        assertThat((String) JsonPath.read(waiting, "$.run.gates")).isEqualTo("ASKING");
        assertThat((List<String>) JsonPath.read(waiting, "$.boxes[?(@.boxId=='gate')].state")).containsExactly("ASKING");
        assertThat((List<String>) JsonPath.read(waiting, "$.boxes[?(@.boxId=='save')].state")).containsExactly("WAITING");
        mvc.perform(get("/api/flows/waiting").header(HEADER, workspace))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].flowName").value("Product meetings"))
                .andExpect(jsonPath("$[0].gateName").value("Check the summary"))
                .andExpect(jsonPath("$[0].runId").value(run));
        // Another workspace sees none of it, nor can it read, answer or stop this gate's run.
        String other = workspace("Not theirs");
        mvc.perform(get("/api/flows/waiting").header(HEADER, other))
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace).param("draft", "true"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("flow-run.waiting"));
        mvc.perform(get("/api/flows/{id}/runs/{run}/gates/gate", flow, run).header(HEADER, workspace))
                .andExpect(jsonPath("$.text").value("A short answer from the fake model."))
                .andExpect(jsonPath("$.lookFor").value("Wrong names"))
                .andExpect(jsonPath("$.decision").doesNotExist());
        mvc.perform(get("/api/flows/{id}/runs/{run}/gates/gate", flow, run).header(HEADER, other))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/flows/{id}/runs/{run}/gates/gate", flow, run).header(HEADER, other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/flows/{id}/runs/{run}/stop", flow, run).header(HEADER, other))
                .andExpect(status().isNotFound());
        // An edit can't be empty, and a reason has a limit.
        mvc.perform(post("/api/flows/{id}/runs/{run}/gates/gate", flow, run).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"APPROVE\",\"text\":\"  \"}"))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.code").value("flow-gate.answer-empty"));
        mvc.perform(post("/api/flows/{id}/runs/{run}/gates/gate", flow, run).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"REJECT\",\"reason\":\"" + "x".repeat(501) + "\"}"))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.code").value("flow-gate.reason-too-long"));
        mvc.perform(post("/api/flows/{id}/runs/{run}/gates/nope", flow, run).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/flows/{id}/runs/{run}/gates/gate", flow, run).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\",\"text\":\"An edited summary.\"}"))
                .andExpect(status().isNoContent());
        String approved = waitForEnd(workspace, flow, run);
        assertThat((String) JsonPath.read(approved, "$.run.status")).isEqualTo("DONE");
        assertThat((String) JsonPath.read(approved, "$.run.gates")).isEqualTo("APPROVED_EDITED");
        mvc.perform(get("/api/flows/{id}/runs/{run}/boxes/gate/answer", flow, run).header(HEADER, workspace))
                .andExpect(jsonPath("$.text").value("An edited summary."));
        mvc.perform(post("/api/flows/{id}/runs/{run}/gates/gate", flow, run).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"REJECT\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("flow-gate.answered"));
        mvc.perform(get("/api/flows/waiting").header(HEADER, workspace)).andExpect(jsonPath("$").isEmpty());
        byte[] edit = jdbc.sql("select answer from flow_gate_checks where run_id = :id")
                .param("id", UUID.fromString(run)).query(byte[].class).single();
        assertThat(new String(edit, StandardCharsets.ISO_8859_1)).doesNotContain("edited summary");

        String rejected = draftRun(workspace, flow);
        waitForEnd(workspace, flow, rejected);
        mvc.perform(post("/api/flows/{id}/runs/{run}/gates/gate", flow, rejected).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"REJECT\",\"reason\":\"Wrong meeting\"}"))
                .andExpect(status().isNoContent());
        String stopped = waitForEnd(workspace, flow, rejected);
        assertThat((String) JsonPath.read(stopped, "$.run.status")).isEqualTo("STOPPED");
        assertThat((String) JsonPath.read(stopped, "$.run.gates")).isEqualTo("REJECTED");
        assertThat((List<String>) JsonPath.read(stopped, "$.boxes[?(@.boxId=='save')].state")).containsExactly("NOT_RUN");
        mvc.perform(get("/api/flows/{id}/runs/{run}/gates/gate", flow, rejected).header(HEADER, workspace))
                .andExpect(jsonPath("$.reason").value("Wrong meeting"));

        String unanswered = draftRun(workspace, flow);
        waitForEnd(workspace, flow, unanswered);
        jdbc.sql("update flow_gate_checks set asked_at = now() - interval '2 hours',"
                        + " waits_until = now() - interval '1 minute' where run_id = :id")
                .param("id", UUID.fromString(unanswered)).update();
        // Out of time, a gate takes no answer, whether or not the clock marked it yet.
        String late = mvc.perform(post("/api/flows/{id}/runs/{run}/gates/gate", flow, unanswered)
                        .header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVE\"}"))
                .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(late, "$.code")).isIn("flow-gate.expired", "flow-gate.answered");
        // What the clock does once a minute; it may have done it already.
        runFlows.goOnAnswered();
        String expired = waitForEnd(workspace, flow, unanswered);
        assertThat((String) JsonPath.read(expired, "$.run.status")).isEqualTo("STOPPED");
        assertThat((String) JsonPath.read(expired, "$.run.gates")).isEqualTo("EXPIRED");
        assertThat((List<String>) JsonPath.read(expired, "$.events[*].kind")).contains("GATE_EXPIRED");

        // A person may stop a run that waits: the gate stops asking.
        String waitingRun = draftRun(workspace, flow);
        waitForEnd(workspace, flow, waitingRun);
        mvc.perform(post("/api/flows/{id}/runs/{run}/stop", flow, waitingRun).header(HEADER, workspace))
                .andExpect(status().is2xxSuccessful());
        String stoppedWaiting = waitForEnd(workspace, flow, waitingRun);
        assertThat((String) JsonPath.read(stoppedWaiting, "$.run.status")).isEqualTo("STOPPED");
        assertThat((List<String>) JsonPath.read(stoppedWaiting, "$.boxes[?(@.boxId=='gate')].state"))
                .containsExactly("NOT_RUN");
        mvc.perform(get("/api/flows/waiting").header(HEADER, workspace)).andExpect(jsonPath("$").isEmpty());
    }

    private String draftRun(String workspace, String flow) throws Exception {
        return JsonPath.read(mvc.perform(post("/api/flows/{id}/runs", flow).header(HEADER, workspace)
                        .param("draft", "true"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.run.id");
    }

    private String waitForEnd(String workspace, String flow, String run) throws Exception {
        for (int tries = 0; tries < 150; tries++) {
            String body = mvc.perform(get("/api/flows/{id}/runs/{run}", flow, run).header(HEADER, workspace))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            if (!"RUNNING".equals(JsonPath.read(body, "$.run.status"))) {
                return body;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The run did not end");
    }

    private String flow(String workspace, String connection, String agent) throws Exception {
        String flow = JsonPath.read(mvc.perform(post("/api/flows").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Product meetings\",\"description\":\"\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(put("/api/flows/{id}", flow).header(HEADER, workspace).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"revision":1,"name":"Product meetings","description":"","draft":{"runs":{"on":"BY_HAND"},
                                "boxes":[
                                {"id":"src","kind":"SOURCE","x":20,"y":100,"source":{"connectionId":"%s"}},
                                {"id":"agent","kind":"AGENT","x":260,"y":100,"agent":{"agentId":"%s","version":1}},
                                {"id":"save","kind":"SAVE","x":500,"y":100,"save":{"folder":"summaries"}}],
                                "lines":[{"from":"src","to":"agent"},{"from":"agent","to":"save"}]}}
                                """.formatted(connection, agent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.problems").isEmpty());
        return flow;
    }

    private String publishedAgent(String workspace) throws Exception {
        String agent = JsonPath.read(mvc.perform(post("/api/agents").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Summary\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
        mvc.perform(put("/api/agents/{id}/draft", agent).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"revision":1,"draft":{"name":"Summary","purpose":"","instructions":"Sum it up.",
                                "skills":[],"tools":["GET_TRANSCRIPT"],
                                "model":{"provider":"anthropic","model":"claude-haiku-5-5","effort":"LOW"}}}
                                """))
                .andExpect(jsonPath("$.problems").isEmpty());
        mvc.perform(post("/api/agents/{id}/publish", agent).header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":2}"))
                .andExpect(jsonPath("$.publishedVersion").value(1));
        return agent;
    }

    private String addPlaud(String workspace) throws Exception {
        String started = mvc.perform(post("/api/mcps/connections").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"address\":\"" + plaud.mcpUrl() + "\"}"))
                .andExpect(jsonPath("$.status").value("SIGNING_IN"))
                .andReturn().getResponse().getContentAsString();
        signIn(JsonPath.read(started, "$.signInUrl"));
        String connection = JsonPath.read(started, "$.id");
        return JsonPath.read(mvc.perform(post("/api/mcps").header(HEADER, workspace)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectionId\":\"" + connection + "\",\"name\":\"Plaud\",\"allowedTools\":"
                                + "[\"list_files\",\"get_transcript\"]}"))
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
