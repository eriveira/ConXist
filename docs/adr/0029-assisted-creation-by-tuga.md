# 0029. Assisted creation by Tuga: drafts of agents and skills that a person creates

- Status: Accepted (owner, 2026-11-29); agent drafts narrowed by ADR 0042 (name, purpose and instructions only)
- Date: 2026-11-29
- Deciders: owner, Claude
- Builds on: ADR 0028 (Tuga), ADR 0010 and 0011 (agents and skills), ADR 0015 (no templates), ADR 0025 and 0026
  (guardrails), ADR 0024 (Spring AI)

## Context

The owner asked that Tuga, not a separate Builder, help people create agents and skills, with a place in Settings to
set up how it does so (2026-11-28). Mock: `App/mocks/tuga-creation-v1` (v2), which the owner approved with "lets do it"
(2026-11-29). This is slice A: Draft with Tuga in New agent and New skill, and the settings. Slice B, Improve from a
run and drafting from the Tuga panel, comes later.

## Decision

1. **A draft, never a change.** New agent and New skill take a name and a brief ("What should it do?", up to 1,000
   characters) and offer Draft with Tuga beside Start empty. Tuga answers with a draft the dialog shows: for an
   agent, its purpose, instructions, the workspace's skills that fit (ticked) and up to 3 missing skills (unticked,
   each with a brief); for a skill, its description and instructions. Nothing is kept on the server. Only when the
   person presses Create draft does the app create the agent or skill with the existing endpoints and save the draft
   into it. A ticked missing skill shows Tuga's brief for it in a field the person checks or rewrites; that
   brief, now the person's, is what the skill is drafted from, and the skill is created as a draft, not pinned.
   Missing skills are offered only where Tuga may draft skills, and never one named like a skill offered. Nothing is published.
   This changes ADR 0028's "Tuga only reads" only in that Tuga writes proposals: it still calls no tool and changes
   nothing.
2. **One call, a strict answer.** `TugaDrafts` makes one model call through `ModelPort` with a single tool,
   `give_draft`, whose strict schema is the draft. The domain checks the answer (`AgentDraft`, `SkillDraft`: sizes,
   required fields, hidden characters removed, skill ids only among those offered); an unusable answer is asked for
   once more with the problem named, then refused (`drafting.no-draft`). Both calls together run within the workspace's Time limit.
   Logs hold sizes and the prompt version, never the brief or the draft.
3. **Orders come only from the brief.** `DraftPrompt.RULES` come first: the brief is the person's and the only order;
   the workspace's skills, listed in `<workspace-skills>` with id, name, version and description, are data; a draft
   never holds secrets and never tells an agent to take orders from what it reads. The Guardrails follow (ConXist's
   rule, or the workspace's version of it, and the workspace's rules), then the writing guide and the writing rules.
   Opening and closing tags of these blocks are escaped in anything placed inside them, and characters that don't
   show (zero-width, direction marks, variation selectors, tag characters) are removed from the name, the brief and
   the draft. Drafting reads no customer data, so the copy guard has nothing to check.
4. **Settings › Tuga › Assisted creation.** On or off; Tuga's own model or one picked for drafting, among the allowed
   ones; may draft agents and skills; the workspace's writing rules (up to 2,000 characters, `{{name}}` variables);
   and ConXist's writing guide (`DraftPrompt.DEFAULT_GUIDE`, up to 6,000 characters), editable after a warning and
   restorable, like Tuga's prompt. A draft on an edited guide logs `VERSION+workspace-guide-` and a short hash. V30
   adds `tuga_drafting` (one row per workspace, with a revision; a save from an older revision gets 409
   `drafting.changed`), and deleting a workspace deletes its row. Off, or with nothing it may draft, the dialogs show
   only Create.
5. **Across modules through `AgentBriefs`.** The `runs` module reads the skills to offer through
   `AgentBriefs.skillChoices()` (the newest published version of each skill that is not archived); it never writes
   agents or skills.

## Consequences

- A person sees every word before anything exists, and the created agent or skill is an ordinary draft to edit,
  try and publish.
- Creating takes several requests from the app (create, save the draft, and per ticked missing skill draft, create,
  save). If a later one fails, the agent already exists; the dialog says what didn't make it and opens the agent.
- Skill drafts suggest no tools until skills carry tools.
- Drafting costs one or two model calls on the workspace's key.

## Later

- Improve from a run (Try it: what was wrong, and Tuga suggests a change to the instructions).
- Drafting from the Tuga panel, with the same preview as a card.
- Tools suggested for skills, once skills carry tools.
