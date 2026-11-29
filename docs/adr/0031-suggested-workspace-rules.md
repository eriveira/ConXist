# 0031. Suggested workspace rules, and Integrations only when it has something

- Status: Proposed (owner's go on mock `App/mocks/rules-defaults-v1`, 2026-11-29)
- Date: 2026-11-29
- Deciders: owner, Claude
- Builds on: ADR 0025 and 0026 (guardrails), ADR 0029 (assisted creation by Tuga), ADR 0027 and 0030 (integrations,
  adding on hold)

## Context

The owner's check of Settings (meeting of 2026-11-29) found three things. "Your writing rules" in Settings › Tuga ›
Assisted creation starts empty, so a workspace that turns drafting on gets no good practice for drafting agents and
skills unless someone writes it. The Guardrails workspace rules start empty too, with one example as a placeholder;
the owner wants more suggestions, and edit, reset and defaults "the same as other places". And Settings ›
Integrations shows an empty page while adding an API is on hold (ADR 0030); the owner chose to hide it until a
workspace has one.

## Decision

1. **Both rule boxes start with ConXist's suggestions.** `runs/domain/SuggestedRules` holds a starter set for each:
   six writing rules on drafting well (one job per agent, names for what it gives back, the shape of the answer,
   where each point came from, read tools unless asked, small reusable skills) and four Guardrails limits (say so
   when the answer isn't there, no secrets in answers, no personal details unless asked, short quotes). A workspace
   that never saved its own text is on the suggestions (stored as `null`, V31) and keeps getting ConXist's updates.
   Saving the suggested text unchanged counts as the suggestions; saving an empty box means no rules.
2. **More suggestions, one press each.** Five more lines per box are offered under it; pressing one adds it as the
   last line, and it shows as added while it is there. Nothing is saved until the person presses Save.
3. **Edit in place, Reset after one question.** These are the workspace's own rules, so editing needs no warning,
   unlike ConXist's rule (ADR 0026) and the writing guide (ADR 0029). Once edited, the card says Edited and offers
   Reset to suggestions, which asks once and puts back ConXist's current set (the API takes a missing `rules` or
   `writingRules` as that).
4. **Still only limits and wording.** The suggested Guardrails rules sit in the same `<workspace-rules>` block after
   ConXist's rule, in agent runs, the Tuga chat and drafting alike, and the writing rules in `<writing-rules>` after
   the guide; neither can change ConXist's fixed rules or the code checks. Because every workspace without its own
   rules now gets them, the prompt versions move (`RunPrompt` and `TugaPrompt` 2026-11-29.1, `DraftPrompt`
   2026-11-29.2), and `SuggestedRulesTest` pins the starter sets so a change to their words moves them again. Logs
   say "ConXist's suggested" instead of a size for a workspace still on them.
5. **Integrations shows only when it has something.** Settings lists Integrations when the workspace has an API, or
   when adding one by its address is allowed (`conxist.connectors.own-servers`). Otherwise the section is hidden and
   its address opens General. Removing the last API keeps the page open with its notice; the section goes the next
   time Settings opens.

## Consequences

- Existing workspaces that never wrote rules (empty text) move to the suggestions when V31 runs; a workspace that
  had emptied its rules on purpose can't be told apart and gets them too, and can empty them again.
- The suggestions are in English, like ConXist's rule and the writing guide; Spanish versions are a later change.
- More suggestions per kind of team (product, support, engineering) can be added to `SuggestedRules` later.
