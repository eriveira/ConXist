# 0058. Flow versions

- Status: Proposed (owner, 2026-12-09: "ok" on the "Flow versions v1" mock, slice 4 of running flows; accepted with
  the pull request)
- Replaced by: ADR 0066 (no versions; what is saved is what runs)
- Date: 2026-12-09
- Deciders: owner, Claude
- Builds on: ADR 0043 (Flows), ADR 0054 (Run now), ADR 0056 (continue after a restart)

## Context

A flow is one draft that saves as it is drawn (ADR 0043), and Run now ran that draft (ADR 0054). Before flows start on
their own (slice 7), a person must be able to change a flow without changing what runs: an agent has numbered versions
for the same reason (ADR 0010). Mock: `App/mocks/flows-versions-v1/`.

## Decision

1. **Publish keeps the draft as the next numbered version, and the newest is live.** `POST /api/flows/{id}/publish`
   with the draft's revision and an optional note (up to 200 characters) adds a row to `flow_versions` (V41: the flow,
   its workspace, the number, the drawing as jsonb, the note and when). A version is never changed. Publish is refused
   on an empty flow (`flow-version.empty`), on a draft with problems (`flow-version.needs-attention`), on a draft that
   does what the live version does (`flow-version.nothing-new`; where boxes sit doesn't count, `FlowGraph.sameWork`),
   and on a stale revision (`flow.changed`); two publishes at once can't take the same number (primary key). A version's
   workspace is tied to its flow's by a composite foreign key, so no version sits under another workspace.
2. **The draft says how it differs.** A flow's view carries `liveVersion` (0 = never published), the live drawing and
   `changed`; the list shows "vN live" or "Not published", and "Changes not published". The page shows a banner while
   the draft differs, with Discard changes, and Publish names what changed (boxes added, removed or changed, lines,
   when it runs), worked out by the app (`versionChanges`, ignoring positions as the API does).
3. **Runs use the live version.** Run now runs the live version (`POST .../runs`, `flow-run.not-published` before the
   first publish); its menu also offers Run the draft (`?draft=true`), to try changes first, and a flow never published
   offers only that. A run keeps the drawing it ran and its version (`flow_runs.version`, null for the draft), shown in
   Runs; problems are checked on the drawing that runs (a live version's own, which the page doesn't list, are refused
   as `flow-run.live-needs-attention`: publish a fixed draft or run the draft). A run continued after a restart (ADR 0056) keeps its own
   drawing and version. Starts on their own (slice 7) will run only the live version.
4. **Versions and Restore.** `GET .../versions` lists them newest first with their note, date and how many runs of each
   are kept; `GET .../versions/{n}` reads one, which opens read-only on the canvas from a dialog (the flow page keeps no
   side panel, owner 2026-12-01). `POST .../versions/{n}/restore` puts its drawing into the draft at the draft's
   revision; nothing is published. Discard changes is Restore of the live version, after a question on the banner.
5. **Agents in a live version stay protected.** `FlowsUsingAgents` counts the agents of the draft and of the live
   version, so an agent a published flow runs can't be deleted after the draft stopped using it.
6. Versions are deleted with their flow (on delete cascade) and with the workspace (through the flow).

## Consequences

- Migration V41 adds `flow_versions` and `flow_runs.version`; it needs the owner's go to apply.
- Old versions are kept as long as the flow; the list shows the newest 100. A limit can come later if they grow.
- Notes are the person's words about a change and are not sealed; they are not for customer data.
- Next: gates that work and the "Waiting for you" list (slice 5).
