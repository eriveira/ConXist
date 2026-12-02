# 0044. Flows: a blank canvas with Add, source boxes and when it runs on the flow

- Status: Proposed (owner, 2026-12-01, meeting "Diseño de producto: Simplificación de flujos y lienzo vacío"; mock v4
  `App/mocks/flows-v4/`, decisions "Leave skills out for now" and "On the flow, next to its name", then "go"; accepted
  with the pull request)
- Date: 2026-12-01
- Deciders: owner, Claude
- Changes: ADR 0043 (points 2, 3, 5 and 7)
- Changed by: ADR 0045 (points 2 and 3: every source the Sources page lists; removing a box asks first)
- Changed by: ADR 0046 (Save to a folder takes any folder of the workspace's own; no file name field)

## Context

The first Flows canvas (ADR 0043) had a palette of blocks on the left, a settings panel on the right and four kinds of
start. In the product review of 2026-12-01 the owner asked for something more modern and simple: no forced palette, a
blank canvas with a big Add in the middle, Delete in the list rather than inside the flow, and the space beside the
canvas kept free (later it may hold a short log of what a flow did, read from its runs with no model call, so the app
stays light on tokens). Connecting and the feedback while connecting come in a later round.

## Decision

1. **A blank canvas with Add.** A new flow opens on an empty canvas with one Add in the middle. Once something is on
   it, Add sits in the corner, and each box that leads nowhere yet (or the one picked) shows a "+" that adds the next
   piece already connected. There is no palette and no side panel.
2. **The Add menu** lists, with a filter: Sources (each source ConXist keeps, upload sources left out, and each storage
   folder agents may read that is no source's, each once per flow), published active Agents, and Save the answer (Save
   to a folder). After a box it lists only what can follow it: no source, and Save to a folder only after an agent.
   Skills stay out for now (owner); an agent follows its own skills.
3. **Source boxes replace starts.** A source box reads one source or one folder (`SourceSettings`, exactly one;
   `flow.source-invalid`). A flow may have several sources; their lines meet at an agent. Lines are refused into a
   source (`flow.line.into-source`) and from a source straight to a save (`flow.line.source-to-save`); the other
   line rules stay. The same source or folder twice is refused (`flow.source-twice`). The problems are
   `source-missing` (no source box), `source-unavailable` (a source the workspace's `sources.SourceCatalog` no longer
   lists, or an upload source), `nothing-in`, `agent-not-picked`, `agent-unavailable` and `folder-not-picked`;
   `start-missing` and `start-twice` are gone.
4. **When it runs is on the flow**, next to its name (owner): on each new meeting or file of its sources (the
   default), on a schedule (hourly from, weekdays, daily, weekly or monthly at a time), or only when someone presses
   Run, with "Runs until" (no end or the last day). It is `FlowRuns` in the draft (`runs`). Source boxes only say what
   they read.
5. **A box's settings open in a small card beside it**: an agent's version, a save's folder, file name and if taken,
   what a source reads, and its lines (folded, with Connect to for a keyboard), with Remove and Done. A line's card
   says what it carries and removes it. Escape or Done closes the card and gives focus back to the box.
6. **The list does the rest.** Each flow's ⋯ menu has Open, Rename (name and what it does, saved on the latest
   revision), Duplicate ("Copy of …", then "Copy of … (2)" when the name is taken, with the same drawing) and Delete
   flow (the same dialog as before). The flow page has no name fields and no Delete.
7. **Stored shape 2.** The draft is stored as `{v: 2, runs, boxes, lines}` in the same jsonb column, so there is no
   migration. Shape 1 drafts still read: the starts give when the flow runs (a schedule keeps its schedule,
   I press Run stays by hand, the rest run on new items, each with its end date); a start that read one source or one
   folder becomes a source box with its lines, and other starts go with their lines. When the starts disagree, or one
   waited on "any source" or no folder, the flow reads as running only by hand, until the earliest end date any start
   had: the safest reading.

## Consequences

- A flow drawn with ADR 0043's starts opens as close as it can: a start on "any source" or with no folder picked has
  nothing to read, so it goes and the flow lists "Add a source".
- A source can still be removed while a flow reads it; the flow then lists `source-unavailable`. A folder source is
  checked only as a safe path inside the workspace's storage, not against the folders agents may read. A draft may
  hold any source id (another workspace's reads as `source-unavailable`, never as found). Running a flow (next step)
  must resolve each source id through the workspace-scoped `SourceCatalog.find`, refuse upload sources, and check each
  folder against the folders agents may read, before it reads anything.
- The canvas is quieter: what to fix shows only once something is on it, and "N to fix" stays next to the name.
- Running flows, versions, the runs history and the log beside the canvas are still to come (ADR 0043, point 8).
