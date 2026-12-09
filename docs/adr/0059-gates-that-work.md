# 0059. Gates that work: a run waits for a person's approval

- Status: Proposed (owner, 2026-12-09: "ok" on the "Gates that work v1" mock, slice 5 of running flows, with the label
  "Waiting for approval"; accepted with the pull request)
- Date: 2026-12-09
- Deciders: owner, Claude
- Builds on: ADR 0048 (the Gate box), ADR 0054 (Run now), ADR 0056 (continue after a restart), ADR 0058 (flow versions)

## Context

A gate could be drawn and saved (ADR 0048), but a flow with one could not run (`flow-run.has-gate`). Slice 5 makes it
work: a run stops at a gate until a person approves what came in, edits it then approves, or rejects it, or until the
gate's time runs out. Mock: `App/mocks/flows-gates-v2/` ("Gates that work v1").

## Decision

1. **A gate asks; the run waits without a thread.** When a gate is ready (what comes into it is done), the runner does
   not start it: the box becomes ASKING, a row in `flow_gate_checks` (V42) records when it asked and until when it
   waits (`waitHours` from the box), and the log says so (`GATE_ASKED`). Boxes on other lines go on. Once nothing else
   runs, the run becomes WAITING (`RUN_WAITING`) and this ConXist lets it go: no thread, no model call, no tokens.
2. **What picks it up again is what was kept.** A person's answer, the clock, or Stop picks a waiting run up: it is
   set RUNNING again (only one request wins, `FlowRunRepository.wake`), rebuilt from its boxes, log and gate checks
   (finished boxes keep their answers), and goes on from the gate. `FlowRunner` holds the run's lock (one of 64,
   shared by hash) while a run starts to wait, is picked up or is answered, so these never cross; a run that can't be
   picked up waits again. A waiting run is not RUNNING, so a restart leaves it waiting; a run cut short while a gate
   asked (another line was running) cancels the check and asks again when it continues, and a gate approved just
   before the restart keeps its approval and gives its answer when the run continues.
3. **Approve, edit then approve, reject.** `POST /api/flows/{id}/runs/{run}/gates/{box}` with `APPROVE` (and the edited
   text, if any) or `REJECT` (and a reason, if any) is taken only while that gate asks, before its time runs out, in a
   run of the same workspace that goes on and is not stopping (`flow-gate.expired` or `flow-gate.answered` otherwise;
   one answer wins, in one update in `GateChecks.decide`). Approved, the gate is DONE and gives the boxes after it what came in, or the person's
   edit; the original stays as the box before's answer. Rejected, the gate does not run and neither do the boxes after
   it; the run ends STOPPED, unless a box failed, which says more: then it ends FAILED (a person's Stop says most). The edit and the reason are sealed (ADR 0004); the reason is never sent to a model, and
   the log names no customer data. Anyone in the workspace may answer until sign-in; the log says "someone in this
   workspace".
4. **A gate never approves by itself.** A clock (`GateClock`, once a minute) marks EXPIRED the checks past their time
   in runs still going on, and lets each run with a gate answered or expired go on: an expired gate stops the run like
   a reject. The same pass picks up a run whose answer a restart kept from going on.
5. **One run at a time still holds.** A waiting run counts as running (`flow_runs_one_running_uq` covers WAITING):
   Run now is refused with `flow-run.waiting`, and Stop stops a waiting run at once, cancelling its checks.
6. **Waiting for approval.** `GET /api/flows/waiting` lists the workspace's gates asking, oldest first. Flows shows them
   at the top ("Waiting for approval", with how long each waited and has left), each flow card says how many wait, and
   the Flows menu item shows the count (read every 30 seconds and after an answer). Check opens the run on its canvas
   (`#/flows/{id}/runs/{run}`).
7. **The check, on the run.** The gate box shows "Waiting for a person · N left" and Check it; the line out of it is
   held. The dialog (the flow page keeps no side panel) shows what came in as text, never run, "Look for" (never sent
   to a model), and what each choice does next: "If you approve" and "If you reject" name the boxes the gate's lines
   lead to, worked out from the drawing by ConXist (`afterGate`), with no model. Runs shows "Waiting for approval" and
   how a gate ended a run (approved, approved with edits, rejected, no one answered), and a run's time counts working
   time apart from waiting (`flow_runs.waited_ms`).

## Consequences

- Migration V42 adds WAITING and ASKING, `flow_runs.waiting_since` and `waited_ms`, and `flow_gate_checks` (tied to its
  run and the run's workspace by one key, with checks that an edit goes only with an approval and a reason only with a
  reject); it needs the owner's go to apply. Gate checks have their own port, `GateChecks` (`JdbcGateChecks`).
- Notifications stay in the app; email comes with email in Capture. Who answered is kept once sign-in exists.
- Sending a rejected answer back to its agent comes with the Review loop (slice 9). Allow a change (slice 6) asks a
  person through the same Waiting for approval list.
