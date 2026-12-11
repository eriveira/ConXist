# 0062. Bitbucket reuses the Atlassian connection a workspace already has

- Status: Superseded by ADR 0065 (owner, 2026-12-11). Parts 1 (same service) and the reused sign-in stay; the move to
  Bitbucket's address is gone: the connection keeps its address and tools, and gains the Repository role.
- Date: 2026-12-10
- Deciders: owner, Claude
- Builds on: ADR 0057 (Bitbucket through Atlassian's MCP server), ADR 0030 (supported servers), ADR 0032 (roles),
  ADR 0061 (servers that only sign in)

## Context

Bitbucket is a supported server at `https://mcp.atlassian.com/v2/mcp?tools=all` (ADR 0057), and `SupportedServer.isAt`
matches that address exactly, query included. The owner had added Atlassian's MCP server earlier, at another of its
addresses, while any server could still be added. Add › Repositories › Bitbucket did not see it, started a new
connection, made the person sign in to Atlassian again, and then offered the server's own name, `atlassian-mcp-server`,
which the earlier row already had: "An MCP server with this name is already in this workspace."

## Decision

1. **Same service = same scheme, host and port.** `SupportedServer.sameServiceAs` is true for another address on the
   supported server's host (never its own address, another host, scheme or port, or an address with a user).
   `McpCatalogue.movesTo(from, to)` allows a move only from an address no supported server has.
2. **The Add list names it.** `GET /api/mcps/supported` gives each supported server not yet added the workspace's
   connection on the same service (`sameService`: id and name), when it has one.
3. **Picking it moves that connection, with its sign-in.** The app starts the connection with the server and the
   supported address (`POST /api/mcps/connections` with `serverId` and `address`). ConXist first lists the address's
   tools with the server's own sign-in, refreshed if it must be (`McpCredentials`), and the connection is ready with no
   credential of its own. Only when there is none it can use (no sign-in, a token the address doesn't take, ADR 0060
   and ADR 0061, or the service refuses it) does the person sign in, as for any server. A move's connection never
   replaces the server's sign-in through Sign in again.
4. **Add moves the row** (`POST /api/mcps/{id}/move`): same id, the name the person kept (the row's own to start), the
   supported address, the tools ticked of those ConXist offers there, and the roles the supported server starts with
   plus any it played that it still can. A tool agents use must stay ticked, else `mcp.tool-in-use` names them. One
   statement writes it, only while the row is still at its old address (`McpServerRepository.moveTo`).
5. **A new connection to a supported server is named after the service** ("Bitbucket", "Plaud"), not the name the
   server gives itself, so two connections to one host never clash on a name.

## Consequences

- One row per service and no second sign-in. The row keeps only Bitbucket's reads (ADR 0057); Jira and Confluence
  tools it had are gone, and the move is refused while an agent uses one.
- A sign-in made before ADR 0057 may carry more scopes than Bitbucket's reads; ConXist still offers and calls only
  those reads. If the earlier sign-in reaches no Bitbucket tool (it was made without Bitbucket's scopes), Add signs in again for Bitbucket's read scopes instead of offering no tools (owner, 2026-12-10: "atlassian-mcp-server offers 0 tools"); the new sign-in replaces the row's on the move. When even a new sign-in gets no Bitbucket tool, the dialog says an Atlassian admin may need to allow Bitbucket for Atlassian's MCP server.
- No migration. No change on screen beyond the name the tools step starts with.
