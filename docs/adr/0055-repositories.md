# 0055. Repositories: GitHub through ConXist's own GitHub App, with a view in Sources

- Status: Accepted (owner, 2026-12-09: the goal, the sign-in, and starting as Source and Tool); amended by ADR 0060 (GitHub always shown, a pasted token without the app)
- Date: 2026-12-09
- Deciders: owner, Claude
- Follows: ADR 0030 (supported sources, each with its own view), ADR 0032 (connections with roles), ADR 0022 (tools
  that change things start unticked)
- Replaces: ADR 0019 and ADR 0020 stay superseded; GitHub comes back as a supported MCP server, not an API template

## Context

The owner wants repositories, GitHub and Bitbucket, in ConXist (2026-12-08). Mock `App/mocks/repositories-v1`
proposed them as connections like Plaud: a new group, Repositories, in Settings › Connections › Add; each plays Source
(its own view in Sources: code, pull requests, commits) and Tool (agents read them). The owner picked "connect and read"
as the first goal, before repository memory and pull request review in flows.

GitHub's official MCP server (`https://api.githubcopilot.com/mcp/`) offers no dynamic client registration, so ConXist
can't sign in to it the way it signs in to Plaud. The owner chose ConXist's own GitHub App (2026-12-09) over a pasted
token: people sign in with GitHub, pick on GitHub which repositories the app may read, and GitHub enforces the app's
read-only permissions.

## Decision

1. **GitHub is a supported server in a new group, Repositories** (`SupportedServer.Group.REPOSITORIES`). It shows in
   Connections › Add only once ConXist's GitHub App is set (`conxist.connectors.github.client-id`, `client-secret`,
   `app-slug`; the app shows only what works). It can play Source and Tool and starts as both, as the mock the owner
   picked shows (screen 5), since the person ticks its read tools for agents as they add it; the Roles button takes
   either off.
2. **Sign-in through ConXist's own app.** `HttpMcpGateway.PresetSignIn` gives GitHub's address a sign-in ConXist
   registered: GitHub's `/login/oauth/authorize` and `/login/oauth/access_token`, the app's client id, PKCE. The client
   secret is sent only to the token endpoint, when exchanging a code and refreshing, and is never stored with a
   connection; it is used only for the sign-in of GitHub's own address. GitHub refuses a code with 200 and an `error`; any token answer with an `error` is a refused sign-in.
   User tokens last 8 hours and are refreshed as before (`McpCredentials`).
3. **Only some tools are offered** (`SupportedServer.offered`, `McpCatalogue.offered`): the reads ConXist's view and
   agents need (`get_file_contents`, `list_branches`, `list_commits`, `get_commit`, `list_pull_requests`,
   `pull_request_read`, `search_code`, `list_tags`, `get_me`), as the app may only read. Every other tool, merging,
   pushing, writing or deleting included, is never listed, kept, shown or called: the list is checked again at every
   call, so a tool kept before is refused too. Opening a pull request or commenting waits for a decision on the app's
   permissions.
4. **The view in Sources** (`#/sources/mcp/{id}`, `RepositoryView`): the repositories the app was given (GitHub's REST
   API, `GET /user/installations` and each installation's repositories, with the person's own token; at most 500), a
   branch, and Code (a folder beside the open file), Pull requests (open or closed, the picked one with its diff) and
   Commits. `GET /api/mcps/{id}/repo...` calls the allowed tools through the same toolbox runs use. "Choose
   repositories on GitHub" opens the app's install page.
5. **Guardrails.** Read only, only while a person looks, nothing kept, `Cache-Control: no-store`. A repository, branch
   and path are checked before any call (`owner/name`, no `..`, no way out of the repository). Files, pull requests,
   comments and diffs are customer data: shown as plain text, never run or rendered, and never followed. An embedded
   text resource in a tool's answer is now read as text, for agents too.
6. **`mvn spring-boot:test-run`** runs a fake GitHub (`FakeGitHubServer`): the app's sign-in, the MCP server (with
   merge, push and delete tools ConXist must not offer) and the installations API, with `acme/web-app` and `acme/api`.

## Registering ConXist's GitHub App (owner, once)

On GitHub, Settings › Developer settings › GitHub Apps › New GitHub App:
- Callback URL: ConXist's MCP callback (`conxist.connectors.redirect-uri`, on this computer
  `http://127.0.0.1:8080/api/mcps/callback`). Expire user authorization tokens: on. Request user authorization during
  installation: off. Webhook: off.
- Repository permissions, all Read-only: Contents, Pull requests, Metadata. Nothing else.
- Where it can be installed: only on this account, until ConXist is hosted.
Then generate a client secret and give the API `CONXIST_GITHUB_APP_CLIENT_ID`, `CONXIST_GITHUB_APP_CLIENT_SECRET` and
`CONXIST_GITHUB_APP_SLUG` (the app's name in its address).

## Consequences

- People read their code in ConXist and agents read it in runs, on GitHub's own read-only grant.
- Public repositories outside the app's installation stay readable by agents' `search_code` and `get_file_contents`, as
  they are to anyone; the view lists only the installation's. REFACTOR LATER: check every agent call's `owner/repo`
  against the installation's list, and let an agent narrow the repositories it reads (mock screen 8).
- Opening a pull request and commenting (mock screen 3) need write permissions on the app: a later decision.
- The answers' shapes follow GitHub's MCP server as documented on 2026-12-09 and are read tolerantly; the first real
  sign-in (UAT on the owner's computer) checks them.
- Next: Bitbucket Cloud through Atlassian's MCP server (ADR 0057; `https://mcp.atlassian.com/v2/mcp`, its own sign-in; the
  Bitbucket workspace must be linked to an Atlassian organization), in its own pull request. Tuga reading repositories
  waits for Tuga to read MCP tools.
