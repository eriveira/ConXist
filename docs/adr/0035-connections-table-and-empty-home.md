# 0035. Connections as one table by role, Sources back in the menu, and an empty Home

- Status: Proposed (owner, 2026-11-29, meeting "Organización de roles en Connections y pantalla Home": the roles should
  be "como una tabla que tú muevas con drag and dropping para arriba o para abajo", and "Home dejarlo vacío
  completamente", since work will start in Flows; on the decision card "Where should sources live once Home is
  empty?" the owner picked "A Sources menu item again"; mock v3 of `App/mocks/connections-v3`, approved with "lets try
  that"; accepted with the pull request)
- Date: 2026-11-29
- Deciders: owner, Claude
- Amends: ADR 0032 (connections with roles, Home lanes)

## Context

ADR 0032 showed Settings › Connections as one column per role, and Home as three lanes: Sources, Agents and Storage.
The owner found the columns wrong for roles and wants a table instead, and Home empty until Flows, the place where
work will start later. With Home empty, the sources need a home of their own.

## Decision

1. **Connections is one table.** Each role (Sources, Storage, Tools) is a group of rows, stacked top to bottom; a
   connection that plays two roles has a row in each. Dragging a row up or down into another group *moves* it: it
   takes that role and leaves the one of the row it was dragged from (ADR 0032 added the role instead). A group it
   can't play is dimmed and takes no drop. The Roles button stays the way to do it from a keyboard or a screen reader,
   and gives or takes off one role. The rules of ADR 0032 still hold: at least one role, only playable ones, Tool stays
   while agents use its tools, and becoming a tool asks first when tools that change things are ticked.
2. **Sources is a menu item again** (Home, Sources, Agents, Skills), at `#/sources`. It has two groups: Kept in
   ConXist (uploads and kept Plaud meetings, each opening its page at `#/sources/{id}`) and Read live (connections that
   play Source, each opening its view beside the list at `#/sources/mcp/{id}`). Uploads and Plaud recordings are added
   from there. The view's address under Home (`#/home/sources/{id}`) moves to the new one.
3. **Home is empty**: only its title, until Flows. The Agents and Storage lanes are gone; agents have their own page
   and storage is in Settings › Connections.

## Consequences

- Web only: no API, migration or data change.
- The app still opens on Agents.
