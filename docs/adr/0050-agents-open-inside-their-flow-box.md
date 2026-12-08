# 0050. Agents open inside their flow box

- Status: Proposed (owner, 2026-12-08: picked "B. The box grows into the agent" from the mock "An agent that opens in
  the flow"; accepted with the pull request)
- Date: 2026-12-08
- Deciders: owner, Claude
- Builds on: ADR 0049 (flow boxes open in place), ADR 0023 (the agent page)

## Context

An agent box's "Open" link left Flows for the Agents page, so a person lost the flow they were building. The owner
asked for the agent to open in the Flows screen, and picked one of three mocked ways (slides in, the box grows into the
agent, full width inside the flow; source `App/mocks/flows-agent-open-v1/`).

## Decision

1. **The box grows into the agent.** Open on an agent box grows, from the box, into a large card over the flow, which
   fades and can't be touched while it is open. The card is the agent's own page, not a copy: the same sections, saves,
   publishing, History and Try it.
2. **One part at a time, in tabs.** What it is, Instructions, Skills, Tools, How it thinks and Try it, as tabs (arrow
   keys, Home and End). The page shows them as before outside a flow.
3. **The flow keeps its version.** A note says the flow uses vN: changes go to the agent's draft, and the flow keeps vN
   until a new version is published and picked on the box. When the card closes the flow reads its agents again, so
   the box shows "vN is published" at once.
4. **Back.** "Back to the flow" or Escape shrinks the card back into the box (300 ms; at once with reduced motion) and
   focus returns to the box's Open.

## Consequences

- No route change: the flow stays where it was, open box and all. The Agents page still opens the agent on its own.
- The card is a dialog named after the agent, with its heading one level below the flow's.
