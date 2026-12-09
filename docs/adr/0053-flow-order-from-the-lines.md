# 0053. ConXist works out a flow's order from its lines

- Status: Proposed (owner, 2026-12-08: "go" on the "Running flows v2" mock and the slice list; accepted with the pull
  request)
- Date: 2026-12-08
- Deciders: owner, Claude
- Builds on: ADR 0043 (flows), ADR 0044 (simpler canvas), ADR 0048 (gate box)

## Context

Running flows comes in slices (owner, 2026-12-08): 1 Show order, 2 Run now with Runs and a live log, 3 continue after a
restart, then flow versions, human gates, automatic starts and more patterns. Before a flow runs, a person should be
able to see what will run first, what runs at the same time and what waits, without picking "in a row" or "in
parallel" anywhere (mock "Running flows v2", screen 1; source `App/mocks/flows-runs-v2/`).

## Decision

1. **The lines decide the order.** A source starts (step 1). Any other box runs once every box with a line into it has
   finished, so its step is one more than the latest of those. Boxes on the same step run at the same time. A box that
   something it needs never reaches is left out and is marked "Won't run". `flowOrder` in `domain/flows.ts` works this
   out; the run engine in the next slice follows the same rule on the API.
2. **Show order, on demand.** A Show order button next to the flow's name puts a short line under each box: "1 · Starts
   here", "2 · After A", "2 · Runs at the same time as B", "3 · Waits for A and B", or for a gate "A person checks what
   A gave". It starts off, so the canvas stays quiet while it is drawn (owner, 2026-12-01), and nothing is saved.
3. **No migration, no API change** in this slice.

## Consequences

- Taking turns when two boxes could change the same thing (mock screen 3) needs each agent's tools and folders, so it
  comes with the run engine.
- The order is shown, not stored: the run works it out again from the version it runs.
