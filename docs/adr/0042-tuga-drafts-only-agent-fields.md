# 0042. Tuga drafts only an agent's name, purpose and instructions, all editable before Create

- Status: Proposed (owner, 2026-12-01, thread "Fix Tuga's new agent draft card": "Instructions should be editable, Why
  proposing missing Skills", then "Please lets only draft for the filds I shared" with the agent page's Name, Purpose
  and Instructions; accepted with the pull request)
- Date: 2026-12-01
- Deciders: owner, Claude
- Changes: ADR 0029 points 1, 2, 3 and 5 (skills that fit and missing skills in an agent's draft)

## Context

Trying New agent › Draft with Tuga, the owner found that the drafted instructions showed as text that could not be
changed, that the "Missing skills" label ran over the instructions box, and that Tuga proposed missing skills nobody
asked for. Tuga did so because ConXist's writing guide and the suggested writing rules told it to name a way of working
the workspace has no skill for as a missing skill instead of writing it into the agent (ADR 0029).

## Decision

1. **The draft is the agent page's first two sections.** Tuga drafts an agent's purpose and instructions only. The
   dialog shows Name, Purpose and Instructions as fields, with the agent page's limits and counters (60, 200 and 8,000
   characters), and Create draft saves what the person left there. Draft again starts over from the brief.
2. **No skills in an agent's draft.** Tuga picks none of the workspace's skills and names none as missing; skills are
   added on the agent page as before. `give_draft` for an agent takes `purpose` and `instructions` only, the prompt no
   longer lists the workspace's skills (`<workspace-skills>` is gone), and `AgentBriefs.skillChoices()` is removed.
3. **The words follow.** ConXist's writing guide drops its line on skills that fit and missing skills, and the
   suggested writing rules drop "name the other as a missing skill" and "Pick tools that only read" (drafts pick no
   tools). Prompt versions move to `2026-12-01.1` (`DraftPrompt`, and `RunPrompt` and `TugaPrompt` because
   `SuggestedRulesTest` pins the suggested rules with them). A workspace that saved its own guide or rules keeps them.
4. New skill is unchanged: Tuga still drafts a skill's description and instructions there.

## Consequences

- A person can change every word of the draft before anything exists, in the same fields the agent page has.
- Creating is two requests (create, save the draft). If the save fails, the agent exists and the dialog opens it.
- No database change.
