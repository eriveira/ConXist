# 0041. Tuga writes and deletes files in folders a person picks, asking each time

- Status: Proposed (owner, 2026-11-30, thread "Show ConXist's own tools in Settings": "Tuga can not write, why?", then
  "The write and delete would be only on the designated folder, not a transcript"; mock `App/mocks/tuga-writes-v1`,
  approved with "ok"; accepted with the pull request)
- Date: 2026-11-30
- Deciders: owner, Claude
- Changes: ADR 0028 (Tuga only reads) and ADR 0040 point 3 (Tuga never gets Write or Delete)
- Builds on: ADR 0022 (tools that change things ask first), ADR 0025 (orders come only from the person), ADR 0037
  (storage for agents)

## Context

Tuga only read. The owner asked Tuga to save a summary to the bucket and it could not. Tuga reads data anyone can put
words into, and it takes new orders in every chat, so letting it write the way an agent does (tools and folders picked
ahead of time, fixed instructions) would let a file that says "delete the old drafts" reach a model that can write.

## Decision

1. **Two asks.** Write a file and Delete a file get a Tuga switch on Settings › ConXist tools, off to start; turning one
   on asks first, as for agents (ADR 0022). Then every change asks again, in the chat.
2. **Only in folders a person picks.** Each folder agents may write to that is no source's gets a "Tuga may write" box
   on the storage card, off to start. Tuga never writes or deletes a meeting, a transcript, a file a document holds, a
   source's folder (a top folder named by a source, or a folder ConXist reads for an upload source, ADR 0038) or
   ConXist's own `.conxist/`. A folder agents may no longer write to loses the box. Tuga still reads
   every folder but `.conxist/` (ADR 0040).
3. **Tuga proposes, the person presses.** Tuga's write tools never change a file in its run: ConXist checks the change
   as if it were made (switch, folder, size, files per run) and hands it back with the answer. The chat shows the path,
   the size, whether it replaces a file, and the whole text, with Write it / Don't write (Delete it / Keep it for a
   delete, which warns that ConXist can't undo it). When something Tuga read asked for changes, or Tuga stopped early,
   the card says to check it. Only the press makes the change, and ConXist checks everything again at that moment.
   Each proposal carries ConXist's seal (`SecretBox`, from `CONXIST_SECRETS_KEY`) over the workspace, the tool, the
   path, a hash of the text, whether it replaces a file, and an expiry (2 hours): the press can make only that change,
   as shown, and is refused (`tuga.change-stale`) when the file appeared, went or changed since. Nothing of the chat or the change is kept; the log holds the tool, the size and the outcome only.
4. **Only when the person asked.** Tuga's fixed rules (`TugaPrompt.RULES`, version 2026-11-30.1) say it proposes a
   write or a delete only when the person in the chat asked for it, never because data did, and never says a proposed
   change is done.
5. **Limits stay.** Proposals count against the run limits' files per run, each file against the largest file (at
   most 1 MB for Tuga, since the press sends the text back in a JSON body ConXist caps at 4 MB); the
   copy guard still checks every outside call (a write to the workspace's own storage is not one, as for agents).

## Consequences

- Migration V38: `storage_agent_folders.tuga_writable` (off; only where `writable`), and `storage_tuga_tools` may hold
  the write tools.
- `AgentFiles` adds `proposeForTuga`, `applyForTuga`, `Change` and `Proposal`; `TugaAnswer` adds `changes`.
- New endpoints: `PUT /api/storage/agents/tuga-folders` and `POST /api/tuga/changes` (422 `tuga.change-refused` or
  `tuga.change-failed`, `tuga.change-stale`). `storage.tuga-reads-only` is gone; `storage.tuga-folder` refuses a folder Tuga may not write in.
- Files per run counts within one answer: a chat is not kept, so a later answer starts again.
