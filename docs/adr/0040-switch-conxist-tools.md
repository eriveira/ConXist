# 0040. Each ConXist tool has a switch for agents and one for Tuga

- Status: Proposed (owner, 2026-11-30, thread "Show ConXist's own tools in Settings": "ConXist tools should be
  configurable to make it available to Agents or Tuga"; mock `App/mocks/conxist-tools-v2`, approved with "ok";
  accepted with the pull request)
- Date: 2026-11-30
- Deciders: owner, Claude
- Changed by: ADR 0041 (Tuga may propose writes and deletes in folders a person picks, made only on the person's
  press; point 3)
- Builds on: ADR 0022 (tools that change things ask first), ADR 0028 (Tuga only reads), ADR 0037 (storage for agents),
  ADR 0038 (Settings › ConXist tools)

## Context

Settings › ConXist tools (ADR 0038) listed ConXist's own tools but changed nothing: the meeting tools were always
there for every agent and for Tuga, and the storage tools' switch for agents sat on the storage card's Agents page.
A workspace could not keep a tool away from its agents, nor choose what Tuga reads with.

## Decision

1. **Two switches per tool** on Settings › ConXist tools: **Agents** (agents may pick it) and **Tuga** (Tuga reads with
   it in the chat). Off for agents, the tool leaves every agent page's list; off for Tuga, Tuga is not offered it.
2. **Defaults keep today's behaviour.** The meeting tools start on for both (no row means on). List files and Read a
   file stay as the workspace set them for agents; Write a file and Delete a file stay off until a person allows them.
   Tuga's storage tools are new and start off.
3. **Tuga only reads** (ADR 0028): Write a file and Delete a file have no Tuga switch, and the API refuses them for
   Tuga (`storage.tuga-reads-only`). Tuga reads the whole of the workspace's own folder, as the person sees it in Sources › In your storage, except
   ConXist's own `.conxist/`, whatever folders agents may reach, and is never given writes. (Changed after the owner
   tried it on 2026-11-30: with no agent folders set, Tuga saw nothing of the bucket.)
4. **What an agent uses stays on for agents.** Turning a tool off for agents is refused while any agent, archived ones
   too, has it in its draft or live version (`conxist-tool.in-use`, `storage.tool-in-use`); the page names those
   agents and links the meeting tools' ones. Allowing a storage tool that changes files asks first, as Connections does
   (ADR 0022).
5. **One place for the tools.** The storage tools' switches move from the storage card to this page; the storage
   card's Agents page keeps the folders and links here.
6. **Checked again at run time.** An agent whose draft has a tool that is off gets the problem
   `conxist-tool-unavailable`, which stops publishing and test runs. Tuga's run is offered only the tools on for it, and
   each storage call is checked again against what Tuga may use now.

## Consequences

- Migration V37: `conxist_tool_switches` (per workspace and meeting tool, for agents and for Tuga) and
  `storage_tuga_tools`. Both are deleted with the workspace.
- `agents` exposes the root port `ConxistTools` (`forTuga()`), which `runs` reads for Tuga's tool list;
  `connectors` gives Tuga its storage tools through `AgentFiles.offerToTuga` and `callForTuga`.
- New endpoints: `GET /api/agents/tools/switches`, `PUT /api/agents/tools/switches/{tool}`,
  `PUT /api/storage/agents/tuga-tools`.
- When ConXist shares tools with coding agents through its own MCP server (ADR 0022 draft), a third switch fits here.
