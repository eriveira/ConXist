# 0066. No versions: what is saved is what runs

- Status: Proposed (owner, 2026-12-11: "lets remove all versioning we have in the sistem on FLows, Agents, Skills", then
  picked "Remove Publish: saved is live"; accepted with the pull request)
- Date: 2026-12-11
- Deciders: owner, Claude
- Replaces: the versions of ADR 0010 (agents publish numbered versions), ADR 0011 (skills publish versions, agents pin
  one and see "vN available") and ADR 0058 (flow versions). Changes ADR 0043 (an agent box pins a version) and ADR 0054
  (Run now runs the live version or the draft).

## Context

Agents, skills and flows each had a draft that saved as it was edited and numbered versions made by Publish. Agents
pinned a skill version, flow boxes pinned an agent version, and runs used the live version of a flow. History, Restore,
Versions, Discard changes and "vN available" let a person move between them. The owner asked to remove versioning from
all three. Asked how, they chose: one copy each, saved as it is typed, and that copy is what runs.

## Decision

1. **One saved definition each.** An agent, a skill and a flow keep one definition with a revision, saved on its own as
   it is edited (409 `*.changed` as before). There is no Publish, History, Restore, Versions, Discard changes, version
   pin or "vN available".
2. **Runs use what is saved.** Try it, flows and Tuga read the agent as it is saved now; an agent reads each skill it
   follows as it is saved now; Run now runs the flow as it is saved now. A flow run no longer names a version.
3. **Ready instead of published.** What stopped Publish now stops a run, and the pages say "Needs attention" with the
   list under "Before it can run". An agent that follows a skill with something to fix has the problem
   `skill-not-ready`; a flow box whose agent has something to fix has `agent-not-ready` (still `agent-unavailable` when
   the agent is gone or archived). The Add menu of a flow offers every active agent.
4. **The API.** `PUT /api/agents/{id}` and `PUT /api/skills/{id}` take `{revision, definition}`; an agent's
   `definition.skills` is a list of skill ids. `PUT /api/flows/{id}` takes `graph`, and an agent box is `{agentId}`.
   The publish, versions and restore endpoints are gone, and so is `?draft=true` on Run now. Agent and flow JSON saved
   before still read: a pinned version number is ignored and dropped at the next save.
5. **Migration V45** keeps each item's draft as its definition (columns `agents.definition`, `skills.definition`,
   `flows.graph`), and drops `agent_versions`, `skill_versions`, `flow_versions`, the published columns and
   `flow_runs.version`.

## Consequences

- Earlier versions are deleted for good when V45 runs. Each item keeps what its draft held, which may differ from what
  was live: a draft with changes never published becomes what runs.
- A change to an agent or a skill reaches every flow that uses it at once. A flow cannot hold an older agent while the
  agent is edited.
- "Changes in flows" and automatic starts (ADR 0058's next steps) will read the saved agent and flow, not a version.
