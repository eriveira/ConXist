# 0065. One connection, several roles: Repository is a role

- Status: Accepted (owner, 2026-12-11: picked "One connection, several roles" and said "ok" to mock
  `App/mocks/connection-roles-v1/`)
- Date: 2026-12-11
- Deciders: owner, Claude
- Supersedes: ADR 0062's move (its "same service" test and the reused sign-in stay)
- Builds on: ADR 0032 (roles), ADR 0035 (one table by role), ADR 0055 and ADR 0057 (GitHub, Bitbucket), ADR 0061

## Context

ADR 0062 let Add › Bitbucket reuse an Atlassian connection a workspace already had by moving it to Bitbucket's address
(`?tools=all`) and keeping only Bitbucket's reads. On the owner's Mac that move was refused, because an agent used one of
the connection's Jira tools, and even when it works it takes tools away. The owner: "after adding bitbucket I am ask for
the MCP, the MCP is already added. The requirement here is to be able to have sources, repositories, tools,
integrations." One connection must play several roles at once: Atlassian is both a Repository (Bitbucket) and a Tool
(Jira, Confluence).

## Decision

1. **Repository is a role.** `ConnectionRole` is `SOURCE, REPOSITORY, STORAGE, TOOL` (V44 adds
   `mcp_servers.plays_repository`). A code host's view (GitHub, Bitbucket) plays Repository, not Source:
   `SupportedServer.view()`. A GitHub or Bitbucket row stored as Source before reads as Repository
   (`McpCatalogue.roles`), so no row is rewritten by the migration.
2. **Reading a code host through a connection.** `McpCatalogue.through(address)` is the code host on another address of
   the connection's service (Bitbucket for any Atlassian address but Bitbucket's own). Add › Bitbucket on a workspace
   with such a connection says "Through {name}, already connected"; picking it starts the connection at Bitbucket's
   address with that row (`serverId`), reuses its sign-in when it reaches a Bitbucket tool, and Add Repository calls
   `POST /api/mcps/{id}/repository`. That gives the row the Repository role and adds Bitbucket's read tools with the
   ticks the person chose (`McpServer.readingAlso`). Its address, name, other tools, ticks, roles and the agents using
   them stay. `POST /api/mcps/{id}/move` is gone.
3. **One sign-in for both.** When the row's sign-in reaches no Bitbucket tool, the new sign-in is for the row's own
   address and asks for the scopes it had plus Bitbucket's reads (`ConnectMcpServer.widened`). Before it is kept,
   ConXist checks it still lists the row's own address; else the connection fails with `mcp.sign-in-loses-tools` and
   nothing is saved.
4. **Calls go where the tool lives.** A Bitbucket tool of such a row is listed and called at Bitbucket's address with the
   row's credential (`McpCatalogue.addressFor`, `McpListing.of`); its other tools at its own address. Check lists both.
   Every call is still checked against ConXist's Bitbucket read list.
5. **Repository comes only from Add.** In the Roles menu a row that reads through can drop Repository (its Bitbucket
   tools go with it; refused with `mcp.repository-tools-in-use` while agents use one) but can't take it back there:
   Add checks the sign-in reaches Bitbucket first.
6. **The page.** Settings › Connections groups rows as Sources, Repositories, Storage, Tools, then Integrations (the
   APIs, out of Tools). A connection's page lists its own tools, then the code host's under its name. Sources gets a
   Repositories group; Flows' source boxes stay Source only.

## Consequences

- No second connection and no second sign-in for one service; nothing an agent uses is taken away by adding Bitbucket.
- The tool cap (200) counts both lists; adding the role is refused (`mcp.too-many-tools`) rather than cut any.
- Bitbucket's tools are routed to Bitbucket's address only while the connection plays Repository; a name both
  addresses list is Bitbucket's, in the list and in the call.
- The sign-in never asks for a Bitbucket write: the scopes it had lose any Bitbucket scope ConXist doesn't read with
  (`SupportedServer.scopeWith`), and a connection that reads Bitbucket signs in again the same way.
- The one token now carries Bitbucket's read scopes at the connection's own address too, so a generic Atlassian tool a
  person ticked there (such as `executeRead`) can read Bitbucket. That is a read, ticked by a person, and named in the
  pull request; a separate token per address is the way out if it ever needs closing.
- V44 needs the owner's go to apply. The owner's existing Atlassian row is untouched until they press Add Repository.
