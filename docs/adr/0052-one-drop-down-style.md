# 0052. One drop-down style

- Status: Proposed (owner, 2026-12-08: "do a pass for UI/UX consistency, I see many different drop-down experiences",
  then "ok" on the mock "Skills without tools", screen "One drop-down style"; accepted with the pull request)
- Date: 2026-12-08
- Deciders: owner, Claude

## Context

The app had 18 browser `<select>` lists styled six different ways, and ConXist's own pop-up panels (the account menu,
the flow list's ⋯ menu, the Roles menu, the Add menus) in four looks. A browser list also opens in the operating
system's own style, which differs between Mac, Windows and phones and ignores the dark theme.

## Decision

1. **Select** (`components/Select.tsx`) is the one way to pick one value from a fixed list. It follows the WAI-ARIA
   select-only combobox pattern: a button with `role="combobox"` and a `listbox` panel, arrows, Home, End, Page Up,
   Page Down, Enter, Space, Escape, Tab and type-ahead (also while closed), groups, disabled options and a placeholder
   for a value no longer offered. The panel is fixed to the viewport, opens below or above where there is room and
   closes on scroll, resize or a click outside. Every native `<select>` is replaced.
2. **Picker** stays the filterable list (the Add menus); **Menu** stays a list of actions (`role="menu"`). Select,
   Picker and Menu share one panel look (`.menu, .select-panel, .flow-more-menu, .roles-menu` in `app.css`) and one row
   look (44 px rows, one hover colour). Each screen keeps only where its panel sits.
3. Tests pick a value with `choose(select, option)` from `testing.ts`.

## Consequences

- Drop-downs look and behave the same on every page, in both themes and on every operating system.
- ConXist now owns the keyboard and screen reader behaviour a browser list gave for free; `Select.test.tsx` pins it.
- On phones the list is ConXist's panel, not the system wheel.
- Left for later: the two type-or-pick folder fields (`<datalist>` in `AgentStorageTools` and `BoxCard`) still use the
  browser's suggestions; they become a Picker with free text when next touched.
