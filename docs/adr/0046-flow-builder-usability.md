# 0046. Flow builder usability: no "to fix" on an empty flow, sources as in Sources, a simpler Save to a folder

- Status: Proposed (owner, 2026-12-01, meeting "Flow Builder Usability: Validation, Source Labels, and Save Settings";
  accepted with the pull request)
- Date: 2026-12-01
- Deciders: owner, Claude
- Changes: ADR 0044 (points 2 and 4: the Add menu's labels and Save to a folder), ADR 0045 (point 1: folder names)

## Context

The owner tried the flow builder and found:

- a new flow showed "1 to fix" before anything was on it;
- storage folders in the Add menu were shown by their path, and an old upload folder is named by its source's id, so
  it read as a long number; the menu did not use the marks the Sources page shows;
- it was not clear where Save to a folder saves (on the computer, or somewhere connected);
- the folder list of Save to a folder could not be used: it offered only folders agents' storage tools may write to
  (ADR 0037), so with none set it was empty and disabled;
- the file name field ("{date} {meeting}.md") and "If the name is taken" asked for something ConXist can decide.

## Decision

1. **An empty flow has nothing to fix, and what is left is named, not counted.** The list shows once a box is on the
   canvas; the empty canvas already says to start with Add. The API still reports `source-missing` for it. The flow
   page has no "N to fix" pill: the list under the head, "Before this flow can run", stays open and says each problem
   with Show (owner, 2026-12-01, "what is this 1 to fix"). The flows list shows no count either: a card shows a small warning mark and "Needs attention" when its flow has a problem, and nothing when it has none (owner, 2026-12-07).
2. **Sources look as they do in Sources.** In the Add menu a kept recorder shows the recorder mark, a connection read
   live shows its logo (as on its Sources card) and a storage folder shows the storage mark. A folder is named after
   its source, as the storage explorer names it: `GET /api/storage/reading` returns `{folder, name}`, and the canvas
   box uses the same name.
3. **Save to a folder says where it saves and takes any folder of the workspace's own.** The card says each answer is
   saved as a file in the workspace's storage (its R2 bucket and folder, or ConXist's storage), never on the
   computer. The folder field lists the top folders of the workspace's own storage and takes a new name (ConXist
   makes it when it first saves). A source's folder and ConXist's own (`.conxist/`) are refused, as are `..` and
   control characters (`saveFolderProblem` in `domain/flows.ts`, `Folders` in the API). The flow saves the answer
   itself, so this is not limited to the folders agents' storage tools may reach (ADR 0037).
4. **File names are ConXist's.** The card has no file name or "If the name is taken" fields: each answer is named after
   its meeting and date, and when the name is taken the time is added, so nothing is replaced. The stored settings
   keep the default (`{date} {meeting}.md`, keep both); drafts that set their own name keep it.

## Consequences

- Running flows (next step) writes Save to a folder files through the workspace's storage, checking the folder again:
  not a source's folder, not `.conxist/`, inside the workspace's own folder.
- "Saving to memory" from an agent came up and was dropped in the same meeting (not now).
