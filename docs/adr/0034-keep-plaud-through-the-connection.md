# 0034. Keep Plaud meetings through the workspace's Plaud connection

- Status: Proposed (owner, 2026-11-29: "Meeting recorder asks for the Plaud sign-in again even though Plaud is
  connected"; mock v2 of `App/mocks/connections-v2`, "Keep Plaud meetings": "alex@acme.test, Already connected. No
  sign-in needed. + Another Plaud account", approved with "sounds good"; accepted with the pull request)
- Date: 2026-11-29
- Deciders: owner, Claude
- Builds on: ADR 0005 (Sign in with Plaud), ADR 0017 (MCP servers), ADR 0030 (supported sources), ADR 0032 (roles)

## Context

A person signs in to Plaud twice: once in Settings › Connections, where Plaud's MCP server plays Source and its view
reads meetings live (connectors module, its own OAuth sign-in), and again in Keep Plaud meetings, where a meeting
recorder keeps copies (capture module, a second OAuth sign-in with its own tokens). It is the same Plaud server and the
same read tools. The owner found the second sign-in confusing. Several Plaud accounts per workspace stay (owner,
2026-11-29).

## Decision

1. **The connection's sign-in is reused, not copied.** Plaud rotates refresh tokens, so two copies of one sign-in would
   sign each other out. A meeting recorder that picks a connection holds no tokens: it names the connection
   (V34 `plaud_sign_ins.connection_id`, `plaud_account_tokens.connection_id`, each row either tokens or a
   connection), and its calls go through the connectors module's API `PlaudAccess`, which uses and refreshes the
   connection's own sign-in. Refreshes of a connection's sign-in now run one at a time per server
   (`McpCredentials`), and a call whose token another call already replaced takes the new one: a background sync and a
   person on the view would otherwise spend the same rotating refresh token and sign each other out. A refused
   sign-in marks only the connection's status (`markStatus`), never a copy of the row read before the call.
2. **Same rules as Plaud's view.** `PlaudAccess` calls only Plaud's read tools (`get_current_user`, `list_files`,
   `get_transcript`, `get_note`), only on a supported Plaud connection of the same workspace that plays Source and
   allows the tool. What Plaud answers is customer data, read the same way as before (ADR 0005).
3. **A connected account is a finished sign-in.** Keep Plaud meetings first lists the workspace's Plaud connections
   (`GET /api/recorders/plaud/connected-accounts`) with the account each signs in as. Picking one
   (`POST /api/recorders/plaud/sign-ins/from-connection`) gives a sign-in that is already finished, so picking
   recordings, the review and the sync are unchanged. "Another Plaud account" signs in on Plaud's page as before.
4. **No account twice.** An account a source already keeps shows as "Already kept" and opens that source; using its
   connection is refused (`plaud.already-kept`), and so is connecting a second source to it by any sign-in, checked
   again when the source is connected.
5. **When the connection goes.** If the connection is removed, stops playing Source, stops allowing a tool, or Plaud
   refuses its sign-in, the source pauses like a signed-out account; Sign in again on Plaud's page gives it tokens of
   its own (the connection is dropped from the row). Meetings already kept stay. The API also accepts a sign-in
   borrowed from a connection there; the app does not offer it yet.

## Consequences

- One sign-in for most people; the connection stays the one place its tokens live and refresh.
- Unticking a Plaud read tool or taking the Source role off now also pauses the meeting recorders that keep through
  that connection. The pause reads "Plaud signed ConXist out of this account", which is close but not exact when the
  connection was removed.
- The refresh lock is in the API's memory: enough while ConXist runs as one process. Hosting more than one needs a row
  lock on the credential.
- Opening the dialog asks Plaud who each connection signs in as, one connection after another.
- Later: let Sign in again pick a connection too; warn before removing a connection that a meeting recorder uses; a
  unique account per workspace in the database.
