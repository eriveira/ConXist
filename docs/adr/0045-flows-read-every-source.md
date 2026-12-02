# 0045. Flows read every source the Sources page lists, and ask before a box leaves

- Status: Proposed (owner, 2026-12-01: "Here I can not add all available sources" and "We should be able to delete
  agents from the card, with a confirmation"; accepted with the pull request)
- Date: 2026-12-01
- Deciders: owner, Claude
- Changes: ADR 0044 (points 2 and 3)
- Changed by: ADR 0046 (folder names and marks in the Add menu)

## Context

The Add menu of a flow (ADR 0044) offered the sources ConXist keeps, leaving upload sources out, and the storage
folders agents may reach with their tools (Settings › Connections › storage › Agents). A workspace whose Sources page
shows a Plaud connection read live and folders with "Agents can read" on saw no source at all in the menu: a
connection that plays Source is not a kept source, and "Agents can read" (ADR 0038) is not the same list as the
folders agents' storage tools may reach (ADR 0037). Removing a box took one press of Remove in its card or the
Delete key, with no way back but Undo the person doesn't have.

## Decision

1. **The Add menu lists every source the Sources page lists**, each once per flow:
   - the sources ConXist keeps, as before (upload sources stay out: since ADR 0038 each one is a folder agents can
     read, offered as that folder);
   - each connection that plays Source (Settings › Connections, ADR 0032), read live; today only Plaud can;
   - each folder of the workspace's storage with "Agents can read" on (ADR 0038), in the workspace's bucket or in
     ConXist's own storage (ADR 0039), listed by `GET /api/storage/reading`.
2. **A source box reads one of three** (`SourceSettings`: `sourceId`, `connectionId` or `folder`, exactly one;
   `flow.source-invalid`). The stored drawing keeps shape 2 with `connectionId` added; drawings saved before have none,
   so no migration.
3. **`source-unavailable`** now also flags a connection that is gone or no longer plays Source (read through the
   connectors root port `PlaudAccess.connections`) and a folder that agents can't read (never turned on, or turned off;
   read through `StoredFileLabels.readingFolders`). A folder drawn from the earlier list of agents' storage folders
   shows this problem until "Agents can read" is on for it. Problems are listed, not refused, as before.
4. **Removing a box asks first.** Each box has a remove button on its corner (shown on hover, focus or when picked;
   always on touch screens). It, Remove in the box's card and the Delete key open a small confirmation beside the box:
   "Remove “name” from this flow?", saying the agent, source or folder itself stays, and how many lines go with it.
   Keep it (focused first), Escape or a click elsewhere changes nothing. Only the box leaves the flow; deleting an
   agent stays on the agent's page (ADR 0013). Removing a line still takes one press: a line is quick to draw again.
5. The "to fix" count next to the flow's name opens the list of what to fix under it.

## Consequences

- Running a flow (the next step) reads a live connection through `PlaudAccess` with its own sign-in and only the read
  tools the workspace allowed, and a folder through the reading folder's upload source. Both are checked again when
  the flow runs, as ADR 0044 says for sources.
- A flow that reads a Plaud connection live and a source that keeps the same Plaud account would see the same meeting
  twice; running decides how to tell them apart.
