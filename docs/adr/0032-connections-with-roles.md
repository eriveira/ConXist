# 0032. Connections with roles, and Home in place of Sources

- Status: Proposed (owner's go on mock v2 of `App/mocks/connections-v2`, 2026-11-29; accepted with the pull request)
- Date: 2026-11-29
- Deciders: owner, Claude
- Changes: ADR 0030 (Sources back in the menu): Sources leaves the menu again, and its sources move to Home
- Changes: ADR 0017 and ADR 0027: Settings › MCPs and Settings › Integrations become one Settings › Connections

## Context

In the meeting "Organizing Storage, Sources, and MCP Navigation" (Plaud, 2026-11-29) the owner found Settings › MCPs,
the Sources page and a planned Storage page redundant: each is a list of services the workspace is connected to, seen
for one purpose. The owner asked for one place where each connection is given what it does, "maybe by drag and dropping
between roles", and for Home to show the sources, agents and storage, with a source opening its view there. The owner
approved mock v2 and the answer on when a role is chosen ("sounds good").

## Decision

1. **Roles.** A connection plays one or more of three roles (`ConnectionRole`): SOURCE (ConXist reads from it, on Home),
   STORAGE (the workspace keeps files there) and TOOL (agents may use the tools a person ticked). It plays at least one.
   V32 keeps them in three columns of `mcp_servers` (`plays_source`, `plays_storage`, `plays_tool`), all null for a
   server added before roles, which plays what it did: a server ConXist has a view for is a source and a tool, any other
   a tool (`McpCatalogue.roles`, the one place that reads them). Roles are saved on their own (`saveRoles`), so editing
   a server's name or ticks never writes over them.
2. **Which roles a service can play** comes from ConXist's list (`SupportedServer.playable`): a source (Plaud) can be a
   source and a tool, a server ConXist has no view for only a tool, and an API (an integration) is always a tool. No
   service can store files yet; Cloudflare R2 is the first (next pull request). A service starts in what its group gives
   (`startRoles`: Plaud as a source only), never as a tool unless a person says so.
3. **Roles do something.** Only a connection that plays Tool is offered to agents (`CallMcpTools.offer`,
   `AllowedMcpTools`, the agent's Tools section) and called by a run (`CallMcpTools.call`, checked on every call);
   only one that plays Source opens its view (`BrowsePlaud`, `plaud.not-a-source`, through `callForView`) and shows on
   Home. A view still calls only the tools the workspace ticked. Giving Tool to a connection whose ticked tools change
   things asks first and names them, since agents may then use them in every later run (ADR 0022).
4. **Giving roles.** `PUT /api/mcps/{id}/roles` sets them: only roles the service can play (`mcp.role-not-playable`), at
   least one (`mcp.role-required`), and Tool stays while an agent uses its tools (`mcp.tool-role-in-use`, 409). In the
   app, Settings › Connections is a board with one column per role; a connection with two roles shows in both.
   Dragging a card into another column gives it that role too, and a column it can't play is dimmed and takes no drop.
   Each card's Roles button does the same with a keyboard or a screen reader, and takes a role off.
5. **One Connections page.** The Settings menu lists Connections (address `#/settings/mcps`, kept) and no longer
   Integrations; APIs added before ADR 0030 show among the tools and still open at `#/settings/integrations/{id}`.
6. **Home.** The menu is Home, Agents, Skills. Home shows three lanes: Sources (what ConXist keeps a copy of, and the
   connections that play Source), Agents (the workspace's agents that are not archived) and Storage (ConXist itself,
   until a storage connection exists). A source with a view opens it beside the lanes (`#/home/sources/{id}`; the old
   `#/sources/mcp/{id}` and `#/sources` open Home). Uploads and Plaud recordings are added from Home. A kept source's
   page stays at `#/sources/{id}`. The app still opens on Agents (owner, 2026-11-27).
7. **Lines that don't fit.** A card's line that ends in "…" opens whole on hover, on focus and on tap (`CutText`).
8. **Where uploads are kept.** The upload dialog says it: the file in ConXist, encrypted, on the server it runs on; the
   text read from it in ConXist, encrypted; deleting it removes both.

## Consequences

- Home's lanes stand alone: wiring sources and storage to agents (workflows) comes later, with its own mock.
- Adding a connection still offers only what ConXist supports, grouped by the role it starts in ("Read from it").
- R2 as Storage (uploads saved there) and reusing the connected Plaud sign-in for "Keep Plaud meetings" follow in their
  own pull requests.
- V32 is a migration: it waits for the owner's go to apply.
