package com.conxist.flows.adapter.persistence;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.conxist.flows.application.GateChecks;
import com.conxist.flows.domain.GateCheck;
import com.conxist.platform.SecretBox;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Gate checks in PostgreSQL (V42). An edited answer and a reason are sealed, each bound to its run and gate, so a
 * sealed value can't be moved to another row (ADR 0004). A person's answer is taken only while the gate asks, in time,
 * in a run of their workspace that still goes on.
 */
@Repository
class JdbcGateChecks implements GateChecks {

    private static final String ASKING_COLUMNS = """
            select g.workspace_id, r.flow_id, g.run_id, g.box_id, g.asked_at, g.waits_until
            from flow_gate_checks g
            join flow_runs r on r.id = g.run_id and r.workspace_id = g.workspace_id
            join flow_box_runs b on b.run_id = g.run_id and b.box_id = g.box_id
            """;

    private final JdbcClient jdbc;
    private final SecretBox box;

    JdbcGateChecks(JdbcClient jdbc, SecretBox box) {
        this.jdbc = jdbc;
        this.box = box;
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
    public boolean decide(UUID workspaceId, UUID runId, String boxId, GateCheck.Decision decision, String answer,
            String reason, Instant at) {
        return jdbc.sql("""
                update flow_gate_checks g
                set decision = :decision, answer = :answer, reason = :reason, decided_at = :at
                where g.run_id = :runId and g.box_id = :boxId and g.workspace_id = :workspaceId
                  and g.decision is null and g.waits_until > :at
                  and exists (select 1 from flow_runs r where r.id = g.run_id and r.workspace_id = g.workspace_id
                              and r.status in ('RUNNING', 'WAITING'))
                  and exists (select 1 from flow_box_runs b where b.run_id = g.run_id and b.box_id = g.box_id
                              and b.state = 'ASKING')
                """)
                .param("decision", decision.name())
                .param("answer", answer == null ? null : seal(answer, runId, "gate-answer:" + boxId))
                .param("reason", reason == null ? null : seal(reason, runId, "gate-reason:" + boxId))
                .param("at", Timestamp.from(at))
                .param("runId", runId)
                .param("boxId", boxId)
                .param("workspaceId", workspaceId)
                .update() == 1;
    }

    @Override
    public void cancelPending(UUID runId, Instant at) {
        jdbc.sql("""
                update flow_gate_checks set decision = 'CANCELLED', decided_at = :at
                where run_id = :runId and decision is null
                """)
                .param("at", Timestamp.from(at))
                .param("runId", runId)
                .update();
    }

    @Override
    public List<GateCheck> of(UUID runId) {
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
                    Timestamp decidedAt = row.getTimestamp("decided_at");
                    return new GateCheck(boxId, row.getTimestamp("asked_at").toInstant(),
                            row.getTimestamp("waits_until").toInstant(),
                            decision == null ? null : GateCheck.Decision.valueOf(decision),
                            answer == null ? null : open(answer, runId, "gate-answer:" + boxId),
                            reason == null ? null : open(reason, runId, "gate-reason:" + boxId),
                            decidedAt == null ? null : decidedAt.toInstant());
                })
                .list();
    }

    @Override
    public List<AskingGate> asking(UUID workspaceId, Instant now) {
        return jdbc.sql(ASKING_COLUMNS + """
                where g.workspace_id = :workspaceId and g.decision is null and g.waits_until > :now
                  and r.status in ('RUNNING', 'WAITING') and b.state = 'ASKING'
                order by g.asked_at
                """)
                .param("workspaceId", workspaceId)
                .param("now", Timestamp.from(now))
                .query((row, n) -> askingGate(row))
                .list();
    }

    @Override
    public List<AskingGate> answeredOrExpired(Instant now) {
        jdbc.sql("""
                update flow_gate_checks g set decision = 'EXPIRED', decided_at = :now
                from flow_runs r
                where r.id = g.run_id and r.workspace_id = g.workspace_id and g.decision is null
                  and g.waits_until <= :now and r.status in ('RUNNING', 'WAITING')
                """)
                .param("now", Timestamp.from(now))
                .update();
        return jdbc.sql(ASKING_COLUMNS + """
                where g.decision in ('APPROVED', 'REJECTED', 'EXPIRED')
                  and r.status in ('RUNNING', 'WAITING') and b.state = 'ASKING'
                order by g.decided_at
                """)
                .query((row, n) -> askingGate(row))
                .list();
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

    /** The same context as the run's other sealed values (JdbcFlowRunRepository). */
    private static byte[] context(UUID runId, String what) {
        return ("flow-run:" + runId + ":" + what).getBytes(StandardCharsets.UTF_8);
    }
}
