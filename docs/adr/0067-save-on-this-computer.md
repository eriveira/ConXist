# 0067. Choose where to save: the workspace's storage or this computer

- Status: Proposed (owner, 2026-12-11: "lets add the ability to select a local folder also", "the experience should be
  like the user would be choosing a location for a file, similar to what happens when a user downloads a file from a
  website", then "lets build it and I will validate in UAT"; accepted with the pull request)
- Date: 2026-12-11
- Deciders: owner, Claude
- Changes: ADR 0046 (Save to a folder saves only in the workspace's storage) and the 12-11 folder drop-down. Mock:
  `App/mocks/local-folder-v1/` ("Choose where to save v2").

## Context

A flow's Save to a folder box saved only in the workspace's storage: its Cloudflare R2 bucket, else ConXist's own
encrypted storage. The owner runs ConXist on their Mac and wants answers saved as plain files in a folder there, picked
the way a browser asks where a download goes.

## Decision

1. **One "Save to" line and a Save-as window.** The box shows where it saves and Choose… or Change…. The window has a
   side list with the workspace's storage and the folders of this computer, a path bar with Up, the folder's folders
   (open on a click) and files (greyed), New folder, and Save here. It replaces the folder drop-down for storage too. A
   source's folder, a folder agents read and ConXist's own show but can't be picked, as `SaveForFlows` refuses them; the
   storage's top folder can't be picked either. A new storage folder is made by saving in it (a bucket has no empty
   folders).
2. **This computer is the computer ConXist runs on**, not the browser's: the API lists and writes its folders. Only the
   folders in `conxist.computer.folders` (`CONXIST_LOCAL_FOLDERS`, comma-separated) are offered, the home folder unless
   set, none when blank; the home folder adds Desktop, Documents and Downloads to the side list and shows as `~`. The
   API listens on this computer only (`LoopbackOnlyGuard`); the change that hosts ConXist must set this list on purpose
   or leave it blank, since there it would be the server's disk.
3. **Safety on the disk** (`ComputerFolders`, `NioComputerDisk`): every call takes the folder's real path and refuses
   one outside the allowed folders, so `..` or a link can't lead elsewhere; hidden folders and files never show and
   can't be picked; links are never listed; a name is one part, without `/`, `\` or `:` and not starting with a dot; a
   file is opened without following a link, and a taken name gets `(2)` unless the box replaces. Files on the computer
   are plain, not encrypted, like files in the workspace's own bucket.
4. **The drawing.** `SaveSettings.place` is `STORAGE` (the default, and what drawings saved before mean) or `COMPUTER`,
   whose folder is absolute (`Folders.onComputer`). A Save box on the computer whose folder can't be reached now, or is
   no longer allowed, has the problem `folder-unavailable`, so the flow shows "Needs attention" and Run now waits. The
   run log's `FILE_SAVED` names the path with `~`, and `place: COMPUTER`.
5. **The API.** `GET /api/computer/folders?path=` (the first allowed folder without one) and `POST /api/computer/folders`
   `{parent, name}`; 404 `computer.off` when none is allowed. The computer is shared by every workspace on it.

## Consequences

- A flow can drop its answers into a folder that opens in Finder, with no bucket.
- Every workspace on the same ConXist can save in the same allowed folders; sign-in, when it is on, does not split them.
- Agents and Tuga still write only to the workspace's storage; writing to this computer from them is a later decision.
