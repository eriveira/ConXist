# 0038. A folder in the workspace's storage is what agents can read, not a separate "Uploaded files" source

- Status: Proposed (owner, 2026-11-30, thread "Connect R2 and build its explorer": "not sure how much sense it have to
  have it separate from R2, it seems redundant"; mock v2 approved with "go", with its defaults: new folders start off,
  and the agents' storage tools stay separate from the switch; accepted with the pull request)
- Date: 2026-11-30
- Deciders: owner, Claude
- Builds on: ADR 0006 and 0008 (deleted meetings stay out), ADR 0033 (Cloudflare R2), ADR 0036 (storage explorer),
  ADR 0037 (storage for agents)

## Context

With a bucket connected, the same files showed twice: as an "Uploaded files" source in Sources, and as that source's
folder in the storage explorer, where uploads went in as they are and were not read. A person had to know which of the
two uploads made the text reach agents.

## Decision

1. **One place to upload.** With storage connected, Sources no longer shows upload sources, and Add has no Upload; files
   go up in the storage explorer only. (Without a bucket, nothing changes yet: a later pull request gives ConXist's own
   storage the same view, and then upload sources go away there too.)
2. **"Agents can read" per folder.** Each folder below the top of the workspace's folder (never `.conxist/`) has a
   switch. On, ConXist reads the text of every file in it, keeps it encrypted like any upload, and agents can use it;
   off, the files are only kept. New folders start off. Turning a folder on or off asks first. Behind the switch is one
   upload source per folder (`reading_folders`, V36: source, workspace, folder, on or off), so reading, documents,
   deletes and the source's own page work as before; the source is named after the folder.
3. **Per file, inside a folder that is on.** A file's switch off deletes its text and keeps it out (the
   `deleted_recordings` table of ADR 0006), and the file stays in the bucket; on lets it in and reads it again.
4. **Uploads into a folder that is on are read** right after they are up; a file ConXist can't read stays in the
   bucket and says so.
5. **Turning a folder off** deletes the text of its files (files stay) and clears its keep-outs; the source stays,
   empty, so turning it on again reuses it.
6. **Existing upload sources become folders that are on**: V36 adds a row for each, folder `{source id}/`, and they
   keep their documents. Uploading to an upload source whose folder is not its own id is refused
   (`upload.use-storage`).
7. **Separate from the agents' storage tools (ADR 0037).** The switch decides what ConXist reads into its own text;
   which folders an agent's tools may list, read or write stays on the storage card's Agents page. A file an agent
   writes into a folder that is on is read when a person turns that file on, or the folder on again.
8. **Limits.** Turning a folder on reads at most 100 files at once; more is refused (`reading.too-many-files`). The top
   of the folder can't be read (`reading.top`).

## Consequences

- One story in the app: files live in storage, and a switch says which ones agents can read.
- Files added straight in Cloudflare are not read until the folder or the file is turned on again.
- A folder has no "some files off" state in its own row; its files show their own switches.

## Refactor later

- Read large folders in the background instead of refusing over 100 files.
- Read new files in a folder that is on without a person, once ConXist watches the bucket.
