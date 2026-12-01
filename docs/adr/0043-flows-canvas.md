# 0043. Flows: a canvas of boxes and lines, with its own menu item

- Status: Proposed (owner, 2026-12-01, thread "Build Flows": "there should be a menu called flow, the interconnection
  should be as we initially planned", "menu should read Flows", then "Lets build the Flows Screen first, develop the
  experience for interconnecting pieces"; accepted with the pull request)
- Date: 2026-12-01
- Deciders: owner, Claude
- Changes: ADR 0035 (Home stays empty; flows no longer go on Home)
- Changed by: ADR 0044 (blank canvas with Add, source boxes, when it runs on the flow, delete from the list)

## Context

Agents and skills can be written, tried and published, but nothing runs them on their own. The owner wants to wire
starts, agents and where answers go into flows. A first mock put each flow as a lane on Home; the owner rejected it
for the November plan: a Flows menu item and, for each flow, a canvas where blocks are dragged in and connected from
one box's dot to another's. The owner asked to build that screen first.

## Decision

1. **Flows is a menu item** after Home (`#/flows`); each flow opens its canvas (`#/flows/{id}`). Home stays empty.
2. **A flow is a graph of boxes and lines**, kept as the flow's draft (V39 `flows.draft`, jsonb, stored shape v1) with
   a revision, saved on its own as the person draws (409 `flow.changed` in another tab). A flow holds up to 60 boxes
   and 120 lines; boxes snap to a 20-pixel grid on a canvas of up to 4,000 by 4,000.
3. **Three kinds of box.** A start: a meeting is kept (one source or any), a file lands in a folder agents may reach,
   on a schedule (hourly from, weekdays, daily, weekly or monthly at a time), or I press Run; every start has "Runs
   until" (no end or the last day). An agent: a published, active agent at a pinned version, which stays until a
   person picks a newer one ("vN is published", Use vN). Save to a folder: a folder agents may write to that is no
   source's, a file name (`{date} {meeting}.md` to start, up to 120 characters, no `/` or `\`, not starting with a
   dot) and Keep both or Replace.
4. **A line carries text.** Agents give back plain text (ADR 0023), so a line has no type and only its two ends are
   checked. A line is refused into a start, out of a save, from a start straight to a save (a start has no answer to
   keep), twice between the same boxes, as a second line into a save, or when it would make a loop. The API refuses
   with `flow.line.<why>`; the web app mirrors the rule, so the canvas says why the moment a line is dropped.
5. **Problems are listed, not refused.** A draft may be half drawn. `start-missing`, `start-twice`, `nothing-in`,
   `agent-not-picked`, `agent-unavailable` (gone, archived or not published at that version) and `folder-not-picked`
   are listed above the canvas, with the box outlined and a Show link; the list shows "N to fix" or "Ready".
6. **Agents through root ports.** Flows read agents through `agents.AgentCards` and answer `agents.AgentUsers`, which
   the agents module adds to its `AgentUses`: an agent a flow uses can't be deleted, and its Delete dialog links the
   flow. A workspace's flows go with it (`WorkspaceData`, order 35).
7. **The canvas is ours.** It is drawn with React, pointer events and SVG curves, with no canvas library: it needs
   only boxes, dots and curves, and stays within the brand tokens. From a keyboard, a box is picked with Enter, moved
   with the arrow keys and removed with Delete, and the panel connects it to any box and lists its lines with Remove.
8. **What comes next.** Running a flow (Run now and the starts), publishing numbered flow versions, the Runs tab with
   a history of each run, the On switch with the daily cap and "Runs until" counting runs, and the agent setting
   "Changes in flows" (Don't make changes by default; Make them without asking after a warning) come in the next
   steps, as in the mock (`App/mocks/flows-v2/`). Until then the app shows the canvas only, with no Run or Publish.

## Consequences

- A person can design and check flows now; nothing runs, so nothing about a flow reaches a model or a tool yet.
- The line rules live in two places (`FlowGraph` and `domain/flows.ts`); `FlowGraphTest` and `flows.test.ts` pin the
  same cases.
- The stored shape is versioned (`v: 1`), so later box kinds and settings can be added without a migration.
