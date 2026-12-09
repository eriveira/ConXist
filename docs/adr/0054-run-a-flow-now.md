# 0054. Run a flow now, box by box, with a live log

- Status: Proposed (owner, 2026-12-08: "go" on the "Running flows v2" mock and the slice list; accepted with the pull
  request)
- Date: 2026-12-09
- Deciders: owner, Claude
- Builds on: ADR 0043 (flows), ADR 0046 (Save to a folder), ADR 0047 (Spring AI tool runner), ADR 0053 (order from the
  lines)

## Context

Slice 2 of running flows (owner, 2026-12-08): Run now, the flow's runs, and a run shown on the canvas with moving lines
and a log on the right (mock "Running flows v2", `App/mocks/flows-runs-v2/`). Nobody watches a run while it works, it
must outlive the page and the request that started it, and what it reads and writes is customer data.

## Decision

1. **Run now runs the saved drawing once, on each source's newest item.** A kept source gives its newest meeting, a
   folder agents can read gives its newest file, and a live Plaud connection gives its newest recording that has a
   transcript (`LiveMeetings`, answered by `BrowsePlaud`; recordings still being transcribed are passed over). A flow
   runs only when nothing needs attention, one run at a time (a partial unique index), and not yet when it has a Gate
   box: what a run does at a gate comes with the human gates slice. The button says why when it can't run.
2. **The lines decide the order, as in ADR 0053.** `RunPlan` starts sources, starts a box once every box into it is
   done, runs boxes ready together at the same time (each on its own virtual thread), and marks a box after one that
   failed "Didn't run". A box with several lines in gets each text under the name of the box it came from.
3. **An agent box runs its pinned published version** through the root port `runs.AgentRuns` (`RunPublishedAgent`):
   the same run as Try it (Spring AI's tool runner, ConXist's gate, Guardrails, copy guard, `report_request`, the
   workspace's run limits), with **only ConXist's own tools that read** (`RunTools.Scope.inFlow`). Tools that change
   files are left out, and so is every MCP server's and API's tool, even one that reads: what it is sent leaves ConXist
   with nobody watching, and a transcript could steer it (security review). The log names what was left out. The text a
   flow hands an agent is not "handed by a person", so the copy guard covers it. The answer must be ANSWERED and not
   empty, else the box fails with the reason.
4. **Save to a folder** writes the text it gets through the root port `connectors.FolderFiles` into the workspace's
   own storage (its bucket, else ConXist's), with the explorer upload's checks (`SaveForFlows`), and never in a source's
   folder or an upload source's reading folder, checked again on every save; the name is the box's
   (`{date} {meeting}.md`, UTC date), with the time added when it is taken (`SaveName`).
5. **Work outside the request runs as its workspace.** `platform.WorkspaceScope` holds the workspace id on the run's
   threads and `CurrentWorkspace` answers with it, so every module keeps reading only that workspace.
6. **Kept, sealed, 90 days.** V40 adds `flow_runs` (status, who started it, the drawing as it ran and agent labels),
   `flow_box_runs` (state, times, failure code and message, an agent's answer) and `flow_run_events` (the log). A
   source box's text is not kept: it stays where it came from (a live Plaud recording stays in Plaud). The answer, the
   failure message (it can name a file), what the run ran on and each log line's details are sealed with the secrets
   key, bound to their run.
   Runs older than 90 days are removed when the workspace starts a new run. Deleting a flow or a workspace deletes its
   runs (foreign key). A run still RUNNING when the API starts was cut short: it becomes STOPPED and the app says so;
   continuing it comes in slice 3.
7. **The log is ConXist's, not a model's.** Each line is a kind and a few facts (a tool's name, a count, a file path),
   worded by the app in English or Spanish; no tokens are spent on it. The app follows a run by asking every second for
   the lines after the last one it has (`GET /api/flows/{id}/runs/{run}?after=N`).
8. **Screens.** Next to the flow's name: Run now (Run again, Running… and Stop, Hide log, Back to the drawing). Build
   and Runs tabs. A run shows on the same canvas: each box says Waiting (for whom), Running with its tools so far,
   Done with its time, Failed or Didn't run; a line moves into the box working on what it carries, is solid once its
   answer arrived and grey dotted when unused; with reduce motion on nothing moves. The log sits on the right (under
   the canvas on narrow screens); a line lights its box, a box picked shows only its lines and, on request, what it gave.
   Runs lists each run with when, what it ran on, how it ended, boxes done and how long it took. Stop lets running
   boxes finish and starts no new one.

## Consequences

- A run whose flow or workspace was deleted stops at its next step and writes nothing more; a run whose own bookkeeping
  fails ends FAILED instead of blocking the flow.
- Runs older than 90 days are removed when the workspace starts a new run; a purge across workspaces comes with
  automatic starts.

- Taking turns when two boxes could change the same thing is not needed while flows only read; it comes with "Changes
  in flows".
- A model call is not retried on its own yet; a failed box fails the branch and the person runs again.
- Endpoints: `POST/GET /api/flows/{id}/runs`, `GET /api/flows/{id}/runs/{run}`, `POST .../stop`,
  `GET .../boxes/{box}/answer`.
