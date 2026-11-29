# 0037. Agents use the workspace's own storage, inside their folders and the run's write limits

- Status: Proposed (owner, 2026-11-29, thread "Connect R2 and build its explorer": asked why an agent could not browse
  or write when permissions are granted, about agent permits and folder scope, and that the write limit be
  configurable; mock v4 screens 10 to 13 of `App/mocks/storage-explorer-v1`, approved with "ok"; accepted with the pull
  request)
- Date: 2026-11-29
- Deciders: owner, Claude
- Builds on: ADR 0022 (tools that change things are ticked after a warning), ADR 0023 (run limits), ADR 0025
  (guardrails and the copy guard), ADR 0033 (Cloudflare R2), ADR 0036 (storage explorer)

## Context

ADR 0036 lets a person browse and upload to the workspace's bucket. The owner wants agents to read and write there
too, but only where a person allows it, and with a write limit the workspace sets.

## Decision

1. **Four storage tools.** List files, Read a file (text, up to 200 KB, as data), Write a file (text) and Delete a
   file (`StorageTool`). The two that read start allowed; the two that change files start unticked and are ticked after
   a warning, which is the approval for every later use (ADR 0022). Settings › Connections › the storage card ›
   Agents (`#/settings/mcps/storage`) ticks them (`storage_agent_tools`, V35; no row = the two that read).
2. **Two levels of folders.** The workspace lists the folders agents may reach (`storage_agent_folders`, up to 50),
   each read only or writable: the most any agent gets. A source's folder can only be read; ConXist's own folder
   (`.conxist/`) is never offered. Each agent picks, on its page, the storage tools it uses and its read and write
   folders inside those (`AgentDefinition.storage`, stored in the definition's JSON, no migration). An agent with a
   storage tool and no folder reaches nothing, and its page says so.
3. **Every call is checked again.** `StorageForAgents` (the connectors port `AgentFiles`) reads what the workspace
   allows on each call (`StorageReach`): reads only inside a folder both the workspace and the agent picked; writes and
   deletes only inside the agent's write folders that lie in a writable workspace folder, never in a source's folder,
   `.conxist/`, or over a file a document holds. Paths go through `StoragePath` as in ADR 0036. A refusal reaches
   nothing and comes back to the model as an error it can act on.
4. **Write limits are run limits.** Settings › General › Run limits gets "Files agents write to storage": the largest
   file (1 to 25 MB, the upload limit; 1 to start) and files per run (0 to 100; 20 to start; 0 stops all writes),
   columns of `workspace_run_limits` (V35). Each run counts its own writes; a delete counts as one too.
5. **Not an outside call.** The storage is the workspace's own, so the copy guard and the outside input limit
   (ADR 0025) do not check what an agent writes there; the folder and size limits do. What a storage tool reads is data
   the copy guard then knows, like any other read.
6. **Try it shows refusals.** A call ConXist stopped before it reached the bucket is a refused step with its reason
   (outside its folders, a source's folder, writes used, file too large, tool no longer allowed), in the person's
   language.
7. **Nothing in use is taken away.** Unticking a tool, removing a folder, making it read only or disconnecting the
   storage is refused while an agent (archived ones too, draft or live version) depends on it, naming the agents
   (`AgentBriefs.storageUses`). The agents module asks the connectors port `AgentStorage` whether a draft's picks are
   still allowed (`storage-unavailable`).

## Consequences

- Tuga does not get the storage tools yet; it reads with ConXist's own read tools (ADR 0028).
- Read a file reads text files; a source's documents are read with ConXist's own `get_transcript`, as before.
- The mock marked a written file "Written by agent …"; R2 object metadata is not written yet, so the explorer does not
  show who wrote a file. A later step can add it with an `x-amz-meta-` header.
- The storage card keeps its single Storage role on the Connections board; its Agents button opens this page instead
  of a Tool row.
- A bucket the workspace made public would let anyone read what an agent writes there. ConXist cannot see a bucket's
  access settings through the S3 API, so keep the bucket private; a later step can say so on the storage card.
- Files agents write stay in the bucket when their workspace is deleted, like other files ConXist did not put there
  for a document (ADR 0036).
