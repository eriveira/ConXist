# 0036. Browse and upload to the workspace's storage from Sources

- Status: Proposed (owner, 2026-11-29, thread "Connect R2 and build its explorer": "lets not connect to R2 and develop
  Explorer", then asked why upload and agents were left out, how uploading works, and about agent permits, folder scope
  and memories; mock v4 of `App/mocks/storage-explorer-v1`, approved with "ok"; accepted with the pull request)
- Date: 2026-11-29
- Deciders: owner, Claude
- Builds on: ADR 0033 (Cloudflare R2 as a workspace's storage), ADR 0035 (Sources groups)

## Context

ADR 0033 sends uploads to the workspace's own Cloudflare R2 bucket, but nobody in ConXist could see what is there.
The owner asked for an explorer, with upload, and for agents to use the bucket later under permissions and folder
limits. Memories and knowledge will also live in the workspace's storage (plan of 2026-11-23), so their place has to
be kept free now.

## Decision

1. **Where.** Sources gets a third group, "In your storage", shown only while the workspace has storage connected.
   Its card opens the view beside the list at `#/sources/storage`; the storage card in Settings › Connections has the
   same Open. Read live, a page of 100 at a time (ListObjectsV2 with a `/` delimiter); nothing is kept.
2. **Only the workspace's own folder.** The view and every call stay inside `{folder}{workspace}/`, so workspaces
   sharing a bucket never see each other's files. Paths are checked in the domain (`StoragePath`): no `..`, `.`, empty
   segment, leading `/`, backslash or control character, at most 900 characters.
3. **Named as people know them.** Capture answers the connectors port `StoredFileLabels`: a top folder named by a
   source's id shows the source's name, and a file an upload put there links to its document (by the reference
   `r2:{connection}:{path}` its document keeps). Other files show "Only in the bucket".
4. **Open and download.** A file ConXist read shows the text Capture keeps; a text file (by its extension) shows its
   own first 200 KB, strict UTF-8; both as plain text, data and never instructions. Any file up to 25 MB downloads
   through ConXist as an attachment (`nosniff`); the R2 key never reaches the browser.
5. **Upload.** In a source's folder, a file ConXist can read joins that source through Capture, as Add › Upload does.
   Elsewhere the person picks "Add to a source" (one they have or a new one) or "Only keep them in the bucket". A file
   ConXist can't read can still be kept in the bucket only. A file kept only in the bucket is not read and agents don't
   see it. A name taken asks Replace or Keep both (`name (2).ext`), up to 99 copies. Up to 25 MB each, as uploads.
6. **ConXist's own folder.** `.conxist/` in the workspace's folder is kept for memories and knowledge: the explorer
   lists it as "Knowledge and memories, managed by ConXist" and writes nothing there, nor any name starting with
   `.conxist-check-` (ADR 0033's check file, which listings leave out). Only the memories and knowledge feature will
   write it, after a person approves (project rule).
7. **Errors.** What R2 answers stays in ConXist. A token that may not list gets `storage.r2-list-denied` with what to
   change in Cloudflare; a file gone gets `storage.file-not-found`.

## Consequences

- `SigV4` signs a query; `R2ObjectStore` lists and checks a key (HEAD); `FakeR2Server` does both, checking signatures.
- Files kept only in the bucket stay there when their workspace is deleted, like files the team put there; ConXist
  removes only the files its documents hold (ADR 0033).
- In a source's folder, a name taken by a document is not asked about: the file is added as a new document, as
  Add › Upload does today.
- Next (second pull request, mock screens 10 to 13): Cloudflare R2 also plays Tool, with List files and Read a file
  (ticked) and Write a file and Delete a file (unticked, ask first); the workspace sets the folders agents may reach and
  each agent its own read and write folders inside them; agents write only to write folders, never a source's folder
  or `.conxist/`; the largest file an agent writes (1 to 25 MB, 1 to start) and files per run (0 to 100, 20 to start)
  are run limits in Settings › General. The copy guard does not check writes into the workspace's own bucket; the
  folder and size limits do.

## Update, 2026-11-30 (owner)

The owner asked to remove the "Where should the files go?" choice. Upload in the explorer now puts every file into the
folder open, as it is, through `BrowseStorage.upload`: ConXist doesn't read it, and no source holds it, also in a
source's folder. Decision 5's "joins that source through Capture", the source picker and New source are gone from the
explorer; a file joins a source only through that source's own Upload (Add › Upload, or the source's page). A name
taken still asks Replace or Keep both, and a source's own file still can't be replaced here.
