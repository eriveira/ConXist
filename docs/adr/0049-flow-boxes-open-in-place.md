# 0049. Flow boxes open in place

- Status: Proposed (owner, 2026-12-07: picked "A. Grows in place" from the mock "Flow boxes that open"; accepted with
  the pull request)
- Date: 2026-12-08
- Deciders: owner, Claude
- Changes: ADR 0044 (a box's settings in a small card beside it)

## Context

A box clicked on the flow canvas opened a small card beside it. The owner wanted the box itself to expand with an
animation and present its options, and picked one of three mocked ways (grow in place, quick actions first, zoom into
focus): https://claude.ai/artifact/WKDCGBhRjNBfHRk3TZvFY8 (source `App/mocks/flows-box-open-v1/`).

## Decision

1. **The box grows into its settings.** A box clicked widens from 200 to 340 pixels and its settings unfold under its
   head, as one piece with it. Done, Escape or a second click closes it; one box is open at a time. A line keeps its
   small card.
2. **The flow makes room.** While a box is open, every box to its right (by where it is saved) slides over by as much as
   the box grew, and the lines follow (`makeRoom` in `domain/flows.ts`). Only how the canvas shows it: nothing of it is
   saved. Dragging another box closes the open one.
3. **Motion.** Widening and sliding move together over 260 ms, eased out (`useGrowing`); the settings unfold with a
   clip. With reduced motion it opens and closes at once.

4. **An open box holds only its own settings** (owner, 2026-12-08, "lets remove it"): its lines section (Lines, Comes
   from, Connect to) is gone. Lines are drawn and removed on the canvas. From a keyboard, L on a box starts a line and
   Enter on the next box ends it (Escape stops; a chip above the box says so), and each line is reached with Tab and
   opens its card, which removes it.

## Consequences

- The settings keep their dialog role and name, so keyboard use and screen readers work as before; focus goes back to
  the box's head when it closes.
- The canvas grows to the right while a box is open, so the page may scroll sideways a little more.
