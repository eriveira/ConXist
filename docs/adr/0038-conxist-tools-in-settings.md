# 0038. Settings lists ConXist's own tools and who uses them

- Status: Proposed (owner, 2026-11-30, thread "Show ConXist's own tools in Settings": "I am not seeing ConXist available
  tools. Should we put ConXist Tools in Settings?"; mock `App/mocks/conxist-tools-v1`, approved with "sounds good";
  accepted with the pull request)
- Date: 2026-11-30
- Deciders: owner, Claude
- Builds on: ADR 0010 (agents), ADR 0028 (Tuga), ADR 0032 (Connections), ADR 0037 (storage for agents)
- Changed by: ADR 0040 (each tool gets a switch for agents and one for Tuga; point 3 no longer holds)

## Context

ConXist's own tools showed in two places only: the meeting tools (List sources, List meetings, Read a transcript) as
the "ConXist" group on each agent's page, and the four storage tools on the storage card's Agents page. Nothing in
the app listed them together, so the owner could not find what ConXist itself offers.

## Decision

1. **Settings › ConXist tools** (`#/settings/tools`), after Connections, lists every tool ConXist itself gives agents
   and Tuga, in two groups: Meetings and documents (always available, they only read) and Your storage. The tools of
   connected servers and APIs stay in Connections, which the page links.
2. **Each tool says who uses it.** Agents in their draft, live version or both, archived ones too
   (`ListToolUses`, `GET /api/agents/tools/uses`), and Tuga for the meeting tools, each linked. A storage tool names the
   agents that use it, as the storage card does (`GET /api/storage/agents` gives names only). A meeting tool's Details
   show its name for the model, its inputs, what it reads and that the run limits apply; they open under the row
   rather than in a side pane, so they read the same on a phone.
3. **One place to change each thing.** The page changes nothing. The meeting tools have no workspace switch (each
   agent picks them); the storage tools show whether agents may use them and link to the storage card's Agents page,
   where their switches and folders stay. Without storage, the group offers Connect storage.
4. **Report a request** is named under the list as a guardrail every run has, linked to Guardrails, not as a tool.

## Consequences

- No migration. One read endpoint in the `agents` module; the web reads the storage tools from the existing
  `GET /api/storage/agents`.
- When ConXist shares tools with coding agents through its own MCP server (ADR 0022 draft), each row here is where a
  "Shared with coding agents" switch would go.
