# 0057. Bitbucket Cloud through Atlassian's MCP server, in the same repository view

- Status: Proposed (owner, 2026-12-09: their Bitbucket workspace is linked to an Atlassian organization, and later
  customers will sign in to their own; accepted with the pull request)
- Date: 2026-12-09
- Deciders: owner, Claude
- Follows: ADR 0055 (repositories, GitHub), ADR 0030 (supported servers), ADR 0032 (roles), ADR 0022 (tools that change
  things)

## Context

Mock `App/mocks/repositories-v1` (screens 1 to 8) has Bitbucket beside GitHub in Connections › Add › Repositories, with
the same view in Sources. Atlassian's MCP server serves Bitbucket Cloud: its own OAuth 2.1 sign-in with client
registration and PKCE, so no ConXist app is needed, and each person signs in to their own Atlassian organization. Its
Bitbucket tools reach only workspaces linked to an Atlassian organization, and the organization's admin must allow the
`read_bitbucket` group. By default its v2 address lists a few tools and hides the rest behind `discover` and
`executeRead`/`executeWrite`, which ConXist can't tick one by one; `?tools=all` lists every tool by name instead
(Atlassian's v1 to v2 upgrade guide, checked 2026-12-09), about 450 of them, Jira and Confluence included, and none
marked read-only.

## Decision

1. **Bitbucket is a supported server in Repositories** at `https://mcp.atlassian.com/v2/mcp?tools=all`
   (`conxist.connectors.bitbucket-address`, `CONXIST_BITBUCKET_MCP_URL`), always offered. It plays Source and Tool and
   starts as both, like GitHub. `SupportedServer.isAt` now also matches the address's own query, so the same server
   without `?tools=all` is not Bitbucket.
2. **Sign-in is Atlassian's own**, found as for any server. The token is asked for the address without its query
   (RFC 8707: a resource has no query; `McpOAuth`). Each workspace's connection is the person's own Atlassian sign-in;
   nothing is shared across customers.
3. **Only Bitbucket's reads are offered** (`BitbucketRepositoryTools.TOOLS`): workspaces, projects, repositories, file
   and folder content, a branch, commits, pull requests, a pull request's diff and comments. Jira, Confluence and the
   other products, pipelines, and every tool that changes something (creating or merging pull requests, comments,
   branches, commits) are never listed, kept, shown or called. The list is applied while the server's tools are read
   (`McpGateway.list(..., keep)`), so 450 tools never crowd out the ones ConXist offers past its 200, and checked again at
   every call (ADR 0055). Since ConXist's own list for a server holds only reads, those tools count as reads and come
   ticked, whatever the server marks.
4. **One repository view for both hosts.** `BrowseRepositories` checks every input and makes every call; each host is a
   `RepositoryTools` (application port) that only names its tools, arguments and answers: `GitHubRepositoryTools` and
   `BitbucketRepositoryTools` (adapters). Bitbucket's repositories are those of the person's workspaces (at most 20
   workspaces, 500 repositories, 10 calls a look); there is no place to pick them, so the view shows no "Choose repositories". Atlassian
   lists no branches, so the branch list is the repository's own and those of its open pull requests. A pull request's
   size is counted from its diff when the host doesn't give it (`DiffCount`). A commit shows its author's name, never
   the email in its author line.
5. **Guardrails stay ADR 0055's**: reads only while a person looks, nothing kept, `no-store`, inputs checked, everything
   a repository holds shown as plain text and never followed.
6. **`mvn spring-boot:test-run`** runs a fake Atlassian MCP server (`FakeAtlassianServer`): its sign-in, 250 other tools
   before Bitbucket's reads and writes, answers inside `data`, workspace `acme` with `acme/web-app` and `acme/api`.

## Consequences

- A person adds Bitbucket with one Atlassian sign-in; agents read code, pull requests and commits through the ticked
  tools, as with GitHub.
- An Atlassian admin who limits which apps may connect must allow ConXist's address (localhost is allowed by default).
- The sign-in asks only for Bitbucket's read scopes (`SupportedServer.readScopes`, `BitbucketRepositoryTools.READ_SCOPES`:
  `read:bitbucket:agent-interface`, the granular `read:*:bitbucket` ones and `offline_access`), those of them Atlassian
  lists; Jira's, Confluence's and every write scope are never asked for. When Atlassian lists none of them, ConXist asks
  for its own reads anyway, so the sign-in fails rather than grants more. The first real sign-in (UAT) checks which
  scopes Atlassian grants.
- The answers' shapes follow what Atlassian's server returned on 2026-12-09 and are read tolerantly; the first real
  sign-in (UAT on the owner's computer) checks them.
- Opening a pull request or commenting, as for GitHub, waits for a later decision.
