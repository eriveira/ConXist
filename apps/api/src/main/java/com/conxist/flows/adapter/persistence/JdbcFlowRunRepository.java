package com.conxist.flows.adapter.persistence;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.conxist.flows.application.FlowRunRepository;
import com.conxist.flows.domain.BoxRun;
import com.conxist.flows.domain.BoxState;
import com.conxist.flows.domain.FlowRun;
import com.conxist.flows.domain.GateCheck;
import com.conxist.flows.domain.RunEvent;
import com.conxist.flows.domain.RunStatus;
import com.conxist.platform.Conflict;
import com.conxist.platform.SecretBox;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Flow runs in PostgreSQL (V40, V42). Answers, gates' edited answers and reasons, what a run ran on and each log line's details are sealed, each bound to its
 * run (and box or line), so a sealed value can't be moved to another row (ADR 0004).
 */
@Repository
class JdbcFlowRunRepository implements FlowRunRepository {

    private static final String RUN_COLUMNS = """
            id, workspace_id, flow_id, status, started_by, started_at, ended_at, graph::text as graph,
            labels::text as labels, ran_on, version, waited_ms""";
    private static final TypeReference<Map<String, String>> LABELS = new TypeReference<>() {
    };
    private static final TypeReference<LinkedHashMap<String, Object>> DETAIL = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final SecretBox box;
    private final JsonFlowGraphs graphs = new JsonFlowGraphs();
    private final JsonMapper json = JsonMapper.builder().build();

    JdbcFlowRunRepository(JdbcClient jdbc, SecretBox box) {
        this.jdbc = jdbc;
        this.box = box;
    }

    @Override
    public void insert(FlowRun run, List<BoxRun> boxes) {
        try {
            jdbc.sql("""
                    insert into flow_runs (id, workspace_id, flow_id, status, started_by, started_at, graph, labels,
                                           version)
                    values (:id, :workspaceId, :flowId, :status, :startedBy, :startedAt, cast(:graph as jsonb),
                            cast(:labels as jsonb), :version)
                    """)
                    .param("id", run.id())
                    .param("workspaceId", run.workspaceId())
                    .param("flowId", run.flowId())
                    .param("status", run.status().name())
                    .param("startedBy", run.startedBy())
                    .param("startedAt", Timestamp.from(run.startedAt()))
                    .param("graph", graphs.write(run.graph()))
                    .param("labels", json.writeValueAsString(run.labels()))
                    .param("version", run.version())
                    .update();
        } catch (DuplicateKeyException running) {
            throw new Conflict("flow-run.already-running", "This flow is running already. Wait for it to end.");
        }
        boxes.forEach(one -> saveBox(run.id(), one));
    }

    @Override
    public void saveBox(UUID runId, BoxRun one) {
        jdbc.sql("""
                insert into flow_box_runs (run_id, box_id, state, started_at, ended_at, answer, failure, message,
                                           tool_calls)
                values (:runId, :boxId, :state, :startedAt, :endedAt, :answer, :failure, :message, :toolCalls)
                on conflict (run_id, box_id) do update set state = excluded.state, started_at = excluded.started_at,
                    ended_at = excluded.ended_at, answer = excluded.answer, failure = excluded.failure,
                    message = excluded.message, tool_calls = excluded.tool_calls
                """)
                .param("runId", runId)
                .param("boxId", one.boxId())
                .param("state", one.state().name())
                .param("startedAt", timestamp(one.startedAt()))
                .param("endedAt", timestamp(one.endedAt()))
                .param("answer", one.answer() == null ? null : seal(one.answer(), runId, "answer:" + one.boxId()))
                .param("failure", one.failure())
                .param("message", one.message() == null ? null : seal(one.message(), runId, "message:" + one.boxId()))
                .param("toolCalls", one.toolCalls())
                .update();
    }

    @Override
    public void addEvent(UUID runId, RunEvent event) {
        jdbc.sql("""
                insert into flow_run_events (run_id, seq, at, box_id, kind, detail)
                values (:runId, :seq, :at, :boxId, :kind, :detail)
                """)
                .param("runId", runId)
                .param("seq", event.seq())
                .param("at", Timestamp.from(event.at()))
                .param("boxId", event.boxId())
                .param("kind", event.kind().name())
                .param("detail", event.detail().isEmpty() ? null
                        : seal(json.writeValueAsString(event.detail()), runId, "event:" + event.seq()))
                .update();
    }

    @Override
    public void ranOn(UUID runId, String ranOn) {
        jdbc.sql("update flow_runs set ran_on = :ranOn where id = :id")
                .param("ranOn", ranOn == null ? null : seal(ranOn, runId, "ran-on"))
                .param("id", runId)
                .update();
    }

    @Override
    public void end(UUID runId, RunStatus status, Instant at) {
        jdbc.sql("update flow_runs set status = :status, ended_at = :at where id = :id")
                .param("status", status.name())
                .param("at", Timestamp.from(at))
                .param("id", runId)
                .update();
    }

    @Override
    public Optional<FlowRun> find(UUID workspaceId, UUID flowId, UUID runId) {
        return jdbc.sql("select " + RUN_COLUMNS
                        + " from flow_runs where id = :id and flow_id = :flowId and workspace_id = :workspaceId")
                .param("id", runId)
                .param("flowId", flowId)
                .param("workspaceId", workspaceId)
                .query((row, n) -> run(row))
                .optional();
    }

    @Override
    public List<FlowRun> list(UUID workspaceId, UUID flowId, int max) {
        return jdbc.sql("select " + RUN_COLUMNS + " from flow_runs where flow_id = :flowId"
                        + " and workspace_id = :workspaceId order by started_at desc limit :max")
                .param("flowId", flowId)
                .param("workspaceId", workspaceId)
                .param("max", max)
                .query((row, n) -> run(row))
                .list();
    }

    @Override
    public List<BoxRun> boxes(UUID runId) {
        return jdbc.sql("""
                select box_id, state, started_at, ended_at, answer, failure, message, tool_calls
                from flow_box_runs where run_id = :runId
                """)
                .param("runId", runId)
                .query((row, n) -> {
                    String boxId = row.getString("box_id");
                    byte[] answer = row.getBytes("answer");
                    byte[] message = row.getBytes("message");
                    return new BoxRun(boxId, BoxState.valueOf(row.getString("state")),
                            instant(row.getTimestamp("started_at")), instant(row.getTimestamp("ended_at")),
                            answer == null ? null : open(answer, runId, "answer:" + boxId), row.getString("failure"),
                            message == null ? null : open(message, runId, "message:" + boxId), row.getInt("tool_calls"));
                })
                .list();
    }

    @Override
    public List<RunEvent> events(UUID runId, int afterSeq) {
        return jdbc.sql("""
                select seq, at, box_id, kind, detail from flow_run_events
                where run_id = :runId and seq > :after order by seq
                """)
                .param("runId", runId)
                .param("after", afterSeq)
                .query((row, n) -> {
                    int seq = row.getInt("seq");
                    byte[] detail = row.getBytes("detail");
                    return new RunEvent(seq, row.getTimestamp("at").toInstant(), row.getString("box_id"),
                            RunEvent.Kind.valueOf(row.getString("kind")), detail == null ? Map.of()
                                    : json.readValue(open(detail, runId, "event:" + seq), DETAIL));
                })
                .list();
    }

    @Override
    public Optional<RunStatus> busy(UUID workspaceId, UUID flowId) {
        return jdbc.sql("""
                select status from flow_runs
                where workspace_id = :workspaceId and flow_id = :flowId and status in ('RUNNING', 'WAITING')
                """)
                .param("workspaceId", workspaceId)
                .param("flowId", flowId)
                .query((row, n) -> RunStatus.valueOf(row.getString("status")))
                .optional();
    }

    @Override
    public List<UUID> runningIds() {
        return jdbc.sql("select id from flow_runs where status = 'RUNNING'").query(UUID.class).list();
    }

    @Override
    public void reopen(UUID workspaceId, UUID runId) {
        int reopened;
        try {
            reopened = jdbc.sql("""
                            update flow_runs set status = 'RUNNING', ended_at = null
                            where id = :id and workspace_id = :workspaceId and status = 'STOPPED'
                            """)
                    .param("id", runId)
                    .param("workspaceId", workspaceId)
                    .update();
        } catch (DuplicateKeyException running) {
            reopened = 0;
        }
        if (reopened == 0) {
            throw new Conflict("flow-run.already-running", "This flow is running already. Wait for it to end.");
        }
    }

    @Override
    public boolean stopRunning(UUID runId, Instant at) {
        jdbc.sql("""
                update flow_box_runs set state = 'NOT_RUN'
                where run_id = :id and state in ('WAITING', 'RUNNING', 'ASKING')
                """)
                .param("id", runId)
                .update();
        cancelGates(runId, at);
        return jdbc.sql("update flow_runs set status = 'STOPPED', ended_at = :at where id = :id and status = 'RUNNING'")
                .param("at", Timestamp.from(at))
                .param("id", runId)
                .update() == 1;
    }

    @Override
    public void park(UUID runId, Instant at) {
        jdbc.sql("update flow_runs set status = 'WAITING', waiting_since = :at where id = :id and status = 'RUNNING'")
                .param("at", Timestamp.from(at))
                .param("id", runId)
                .update();
    }

    @Override
    public boolean wake(UUID runId, Instant at) {
        return jdbc.sql("""
                update flow_runs set status = 'RUNNING',
                    waited_ms = waited_ms
                        + greatest(0, floor(extract(epoch from (cast(:at as timestamptz) - waiting_since)) * 1000))::bigint,
                    waiting_since = null
                where id = :id and status = 'WAITING'
                """)
                .param("at", Timestamp.from(at))
                .param("id", runId)
                .update() == 1;
    }

    @Override
    public void ask(UUID runId, UUID workspaceId, String boxId, Instant at, Instant until) {
        jdbc.sql("""
                insert into flow_gate_checks (run_id, box_id, workspace_id, asked_at, waits_until)
                values (:runId, :boxId, :workspaceId, :at, :until)
                on conflict (run_id, box_id) do update set asked_at = excluded.asked_at,
                    waits_until = excluded.waits_until, decision = null, answer = null, reason = null, decided_at = null
                """)
                .param("runId", runId)
                .param("boxId", boxId)
                .param("workspaceId", workspaceId)
                .param("at", Timestamp.from(at))
                .param("until", Timestamp.from(until))
                .update();
    }

    @Override
    public boolean decide(UUID runId, String boxId, GateCheck.Decision decision, String answer, String reason,
            Instant at) {
        return jdbc.sql("""
                update flow_gate_checks set decision = :decision, answer = :answer, reason = :reason, decided_at = :at
                where run_id = :runId and box_id = :boxId and decision is null
                """)
                .param("decision", decision.name())
                .param("answer", answer == null ? null : seal(answer, runId, "gate-answer:" + boxId))
                .param("reason", reason == null ? null : seal(reason, runId, "gate-reason:" + boxId))
                .param("at", Timestamp.from(at))
                .param("runId", runId)
                .param("boxId", boxId)
                .update() == 1;
    }

    @Override
    public void cancelGates(UUID runId, Instant at) {
        jdbc.sql("""
                update flow_gate_checks set decision = 'CANCELLED', decided_at = :at
                where run_id = :runId and decision is null
                """)
                .param("at", Timestamp.from(at))
                .param("runId", runId)
                .update();
    }

    @Override
    public List<GateCheck> gates(UUID runId) {
        return jdbc.sql("""
                select box_id, asked_at, waits_until, decision, answer, reason, decided_at
                from flow_gate_checks where run_id = :runId order by asked_at
                """)
                .param("runId", runId)
                .query((row, n) -> {
                    String boxId = row.getString("box_id");
                    String decision = row.getString("decision");
                    byte[] answer = row.getBytes("answer");
                    byte[] reason = row.getBytes("reason");
                    return new GateCheck(boxId, row.getTimestamp("asked_at").toInstant(),
                            row.getTimestamp("waits_until").toInstant(),
                            decision == null ? null : GateCheck.Decision.valueOf(decision),
                            answer == null ? null : open(answer, runId, "gate-answer:" + boxId),
                            reason == null ? null : open(reason, runId, "gate-reason:" + boxId),
                            instant(row.getTimestamp("decided_at")));
                })
                .list();
    }

    @Override
    public List<AskingGate> asking(UUID workspaceId) {
        return jdbc.sql("""
                select g.workspace_id, r.flow_id, g.run_id, g.box_id, g.asked_at, g.waits_until
                from flow_gate_checks g
                join flow_runs r on r.id = g.run_id and r.workspace_id = g.workspace_id
                join flow_box_runs b on b.run_id = g.run_id and b.box_id = g.box_id
                where g.workspace_id = :workspaceId and g.decision is null
                  and r.status in ('RUNNING', 'WAITING') and b.state = 'ASKING'
                order by g.asked_at
                """)
                .param("workspaceId", workspaceId)
                .query((row, n) -> askingGate(row))
                .list();
    }

    @Override
    public List<AskingGate> answeredOrExpired(Instant now) {
        jdbc.sql("""
                update flow_gate_checks g set decision = 'EXPIRED', decided_at = :now
                from flow_runs r
                where r.id = g.run_id and g.decision is null and g.waits_until <= :now
                  and r.status in ('RUNNING', 'WAITING')
                """)
                .param("now", Timestamp.from(now))
                .update();
        return jdbc.sql("""
                select g.workspace_id, r.flow_id, g.run_id, g.box_id, g.asked_at, g.waits_until
                from flow_gate_checks g
                join flow_runs r on r.id = g.run_id and r.workspace_id = g.workspace_id
                join flow_box_runs b on b.run_id = g.run_id and b.box_id = g.box_id
                where g.decision in ('APPROVED', 'REJECTED', 'EXPIRED')
                  and r.status in ('RUNNING', 'WAITING') and b.state = 'ASKING'
                order by g.decided_at
                """)
                .query((row, n) -> askingGate(row))
                .list();
    }

    @Override
    public int deleteStartedBefore(UUID workspaceId, Instant before) {
        return jdbc.sql("delete from flow_runs where workspace_id = :workspaceId and started_at < :before")
                .param("workspaceId", workspaceId)
                .param("before", Timestamp.from(before))
                .update();
    }

    private FlowRun run(ResultSet row) throws SQLException {
        UUID id = row.getObject("id", UUID.class);
        byte[] ranOn = row.getBytes("ran_on");
        return new FlowRun(id, row.getObject("workspace_id", UUID.class), row.getObject("flow_id", UUID.class),
                RunStatus.valueOf(row.getString("status")), row.getString("started_by"),
                row.getTimestamp("started_at").toInstant(), instant(row.getTimestamp("ended_at")),
                graphs.read(row.getString("graph")), json.readValue(row.getString("labels"), LABELS),
                ranOn == null ? null : open(ranOn, id, "ran-on"), row.getObject("version", Integer.class),
                row.getLong("waited_ms"));
    }

    private static AskingGate askingGate(ResultSet row) throws SQLException {
        return new AskingGate(row.getObject("workspace_id", UUID.class), row.getObject("flow_id", UUID.class),
                row.getObject("run_id", UUID.class), row.getString("box_id"), row.getTimestamp("asked_at").toInstant(),
                row.getTimestamp("waits_until").toInstant());
    }

    private byte[] seal(String text, UUID runId, String what) {
        return box.seal(text.getBytes(StandardCharsets.UTF_8), context(runId, what));
    }

    private String open(byte[] sealed, UUID runId, String what) {
        return new String(box.open(sealed, context(runId, what)), StandardCharsets.UTF_8);
    }

    private static byte[] context(UUID runId, String what) {
        return ("flow-run:" + runId + ":" + what).getBytes(StandardCharsets.UTF_8);
    }

    private static Timestamp timestamp(Instant at) {
        return at == null ? null : Timestamp.from(at);
    }

    private static Instant instant(Timestamp at) {
        return at == null ? null : at.toInstant();
    }
}
