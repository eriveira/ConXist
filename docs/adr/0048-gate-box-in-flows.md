# 0048. A Gate box in flows: a person checks an agent's answer

- Status: Proposed (owner, 2026-12-07: "for now lets add 'add gate' as an option in the flow screen"; accepted with
  the pull request)
- Date: 2026-12-08
- Deciders: owner, Claude
- Builds on: ADR 0023 (answers are plain text), ADR 0043, ADR 0044, ADR 0046; plan "Human gates in flows" and mock
  "Human gates v1" (2026-12-07)

## Context

The owner wants a person to be able to check an agent's answer before a flow goes on. Flows do not run yet, so this
step only draws and saves the gate; what happens while a run waits (the "Waiting for you" list, approve, edit then
approve, reject, the time limit) comes with running flows.

## Decision

1. **A Gate box.** The Add menu has a group "A person" with Gate, offered on the blank canvas and after an agent or
   another gate. Its card holds what the person is asked (the box's name, up to 80 characters, "Check the answer" to
   start), what to look for (optional, up to 500, shown to the person, never to an agent) and how long it waits (1
   hour to 7 days, 2 days to start). Stored in the draft's box as `gate {name, lookFor, waitHours}`; no migration.
2. **Lines.** A gate checks what an agent gave back, so a line from a source straight into a gate is refused
   (`flow.line.source-to-gate`), and a gate takes one line in (`flow.line.gate-takes-one`). Its answer goes on
   unchanged, so a gate leads to an agent, a Save, or another gate.
3. **Problems.** A gate with nothing in is `nothing-in`; a gate that leads nowhere is `nothing-after` (it would hold
   nothing back).
4. **No typed answers.** The person reads the plain text; only their decision will be structured, so ADR 0023 holds.
5. **Nothing runs yet.** The app says what the gate will do when the flow runs, in its card; it shows no waiting list
   or decision until flows run (the app shows only what works). The product page marks the waiting list "coming soon".

## Consequences

- When runs come, a run that reaches a gate stops with no model call and no tokens until a person decides or the time
  runs out; an expired gate never approves (plan, open decisions with the owner).
- The board hint under the canvas is centered (owner, 2026-12-08).
- ADR 0059 makes gates work when flows run: a run waits at a gate for a person's approval.
