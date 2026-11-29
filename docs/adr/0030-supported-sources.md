# 0030. Supported sources: a list of MCP servers, each with its own view in Sources

- Status: Proposed (owner's go on mock v2, 2026-11-29; accepted with the pull request)
- Date: 2026-11-29
- Deciders: owner, Claude
- Changes: ADR 0017 (any MCP server by its address) and ADR 0027 (any API by its address): both on hold, the code stays
- Changes: ADR 0022 (Sources out of the menu): Sources is back in the menu
- Changed by: ADR 0031 (Connections with roles): Sources leaves the menu, its sources move to Home

## Context

The owner wants people to look through what their workspace reads, as the old Sources page did for Plaud, and asked
whether to build one generic viewer or an experience per MCP server. Claude recommended a generic explorer (mock v1,
`App/mocks/sources-explorer-v1`); the owner chose a specific experience per source (2026-11-29): "we should develop
what every MCP deserves", and, for now, people do not add any MCP server or API by its address; ConXist adds support
for servers one by one. Mock v2 (`App/mocks/sources-explorer-v2`) was approved ("ok"), with Plaud first.

## Decision

1. **A list of supported servers.** Settings › MCPs › Add opens the servers ConXist supports, grouped by what they
   give (`SupportedServer.Group`; one group for now, Sources). Picking one starts the usual connection at the address
   ConXist knows (`conxist.connectors.plaud-address`, by default `https://mcp.plaud.ai/mcp`): its own sign-in, then
   the tool ticks, unchanged (ADR 0017, ADR 0022). `GET /api/mcps/supported` lists them, each with the workspace's
   server at that address when it was added.
2. **Adding by address is on hold.** `conxist.connectors.own-servers` (off by default, `CONXIST_OWN_SERVERS`) lets a
   person add any MCP server or API by its address again. Off, the API refuses any other address
   (`mcp.not-supported`) and any new API (`integration.not-supported`), and the app offers neither. Servers and APIs
   added before keep working for agents, and Settings still manages them.
3. **Each supported server has its own view.** A server a workspace added at a supported address gets that server's
   view (`view` on the server, matched by scheme, host, port and path). A server with no view only serves agents, and
   Sources says so without offering a way in.
4. **Sources is back in the menu** (Home, Agents, Skills, Sources). It shows what ConXist keeps a copy of (Plaud
   accounts and uploads, their pages unchanged) and, apart, the MCP servers it reads live.
5. **Plaud's view** (`#/sources/mcp/{id}`): the meetings, newest first and grouped by day, 20 at a time, with a filter
   on the titles shown; the open meeting sits beside the list (below it on a phone, the newest open first), with Summary and Transcript tabs and the transcript 200 lines at a time. The API
   (`/api/mcps/{id}/plaud/...`) calls Plaud's `list_files`, `get_note` and `get_transcript` through the same toolbox
   runs use (`McpToolbox.call`): only a tool the workspace allowed, refreshed sign-in, the same answer cap. A tool
   that is not allowed is refused before any call (`plaud.tool-not-allowed`).
6. **Guardrails.** A view calls only read tools, only while a person looks, and keeps nothing; answers are sent with
   `Cache-Control: no-store`. Plaud's text is customer data: read from inside its untrusted-data block, shown as plain
   text, links never made clickable, and never handed to a model. Logs hold ids only.

## Consequences

- No model call and no token cost: a view is plain tool calls.
- Each new source is a mock, the owner's go, a view and its tests. Atlassian (Jira issues, Confluence pages) is the
  likely next one. A Tools group appears with the first supported server that only acts.
- Plaud's MCP is reached two ways: as a stored source (capture module, ADR 0005) and as a live MCP server here. The
  answer reading is duplicated in `JacksonPlaudAnswers`. REFACTOR LATER: one Plaud reader shared through a port.
- Two details of the mock wait on Plaud: the account line in the header and the speaker count on each row.
  `list_files` gives neither, and asking per meeting would cost one call per row. The open meeting names its speakers.
- While adding is on hold, servers and APIs added before keep working, and an API added before keeps its address.
- "Produced": nothing a run or Tuga makes is kept yet, so Sources shows only what the workspace reads.
