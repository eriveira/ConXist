# 0039. A workspace with no bucket keeps its files in ConXist's own storage, browsed the same way

- Status: Proposed (owner, 2026-11-30, thread "Connect R2 and build its explorer": mock v2 screen 8, "No bucket
  connected", approved with "go"; accepted with the pull request)
- Date: 2026-11-30
- Deciders: owner, Claude
- Builds on: ADR 0004 (encryption at rest), ADR 0033 (Cloudflare R2), ADR 0036 (storage explorer), ADR 0038 (folders
  agents can read)

## Context

ADR 0038 made the storage explorer the one place to upload, but only for workspaces with a bucket connected. A
workspace without one still had "Uploaded files" sources and their own upload dialog, so the app told two stories.

## Decision

1. **"Your storage" is always there.** Sources › In your storage shows the bucket the workspace connected, else
   "ConXist storage" ("Encrypted, on ConXist"), with a link to connect a bucket. Its view works the same: folders,
   files, text, download, upload, and "Agents can read" per folder and file.
2. **Upload lives only there.** Sources lists no upload sources and Add has no Upload, with or without a bucket. An
   upload source's own page links to the storage instead of its own upload dialog, which is gone. The API's upload to a
   source stays, for now, for what already calls it.
3. **The same files Capture always kept.** ConXist's own storage is the folder Capture keeps uploads in
   (`conxist.capture.storage-root`), each file sealed with the key it is kept under, as `LocalFileStore` does: an
   upload source's files show in its folder, named after it, and their documents still find them. A new file's key is
   `{workspace}/{path}`, and that is its reference too.
4. **One way in.** `StoragePlaces` gives every call of the explorer and of `WorkspaceStorage` the workspace's place:
   its bucket, else ConXist's own (`LocalObjectStore`, an `ObjectStore` on the disk). Keys go through `StoragePath`
   and are checked again on the disk, so no call leaves the storage folder or the workspace's own folder.
5. **Agents' storage tools stay with a bucket** (ADR 0037). They write and delete only in a bucket the workspace
   connected; ConXist's own storage is what people upload, and what agents read through the folders that are on.
6. **Connecting a bucket later** sends new uploads there, as before; files kept in ConXist stay there and show again
   if the bucket is disconnected.

## Consequences

- A new workspace can upload on day one, and one place explains where files are and what agents read.
- File contents in ConXist's storage are encrypted; folder and file names on its disk are not.
- While a bucket is connected, files kept in ConXist before are not shown in the explorer; their documents still work.

## Refactor later

- Seal folder and file names too, or keep names in the database.
- Retire the API's upload to a source once nothing calls it.
