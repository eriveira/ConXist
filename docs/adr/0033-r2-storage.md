# 0033. Cloudflare R2 as a workspace's storage

- Status: Proposed (owner, 2026-11-29: "for the uploads lets use the connected Storage", "Lets start with R2"; mock v2
  of `App/mocks/connections-v2`, "Connect Cloudflare R2"; accepted with the pull request)
- Date: 2026-11-29
- Deciders: owner, Claude
- Builds on: ADR 0032 (connections with roles: the Storage role), ADR 0004 (encryption at rest)

## Context

Uploads were kept on the disk of the server ConXist runs on, encrypted, and the owner could not tell where. The owner
asked for uploads to go to the storage the workspace connects, starting with Cloudflare R2. ADR 0032 gave connections a
Storage role, which no service could play yet.

## Decision

1. **One storage per workspace.** Settings › Connections › Add lists Cloudflare R2 under "Keep files". A workspace
   connects one bucket and an optional folder in it, with an R2 API token made for that bucket (Account ID, Access key
   ID, Secret access key). The secret is checked, sealed with the platform's SecretBox bound to its row, and only its
   last 4 characters show (V33 `storage_connections`, one row per workspace). The card sits in the Storage column.
2. **Checked before it is saved.** Test connection and Connect both write, read and remove a small file in the folder.
   What R2 answers stays in ConXist; the person reads what to do (`storage.r2-denied`, `storage.r2-no-bucket`,
   `storage.r2-unreachable`, `storage.r2-refused`), under the field it is about.
3. **Signed without an SDK.** `R2ObjectStore` calls R2's S3-compatible API path-style and signs each request with
   AWS Signature Version 4 (`SigV4`, region `auto`), checked against AWS's published example. It never follows a
   redirect. The account id is 32 hexadecimal characters, so it cannot point the host anywhere else.
4. **Uploads go there.** Capture keeps each new upload where its workspace keeps files (`RoutingFileStore`): in R2 at
   `{folder}{workspace}/{source}/{file}` when connected (`WorkspaceStorage`, the connectors module's API), else in
   ConXist as before. The document's key says which (`r2:{connection}:{path}`). The text read from a file stays in
   ConXist, encrypted, so agents can use it. In R2 the file is kept as it was uploaded: it is the workspace's own
   bucket, encrypted at rest by Cloudflare, and the team can open it there.
5. **Switching and disconnecting.** A workspace with storage switches only after the dialog says new uploads go to the
   new bucket and earlier files stay where they are (`storage.exists` until it does). Disconnecting asks first; new
   uploads are kept in ConXist again. Deleting a document removes its file from the bucket that holds it, when that is
   still the workspace's storage; one left in an earlier bucket stays there and is logged by id. Deleting a workspace
   removes the files it put in its current bucket, once the deletion has committed.
6. **Where files are kept is said.** The upload dialog names the bucket and folder; Home's Storage lane shows
   Cloudflare R2 in place of ConXist.

## Consequences

- `mvn spring-boot:test-run` runs a fake R2 (`FakeR2Server`) that checks signatures and logs its account, bucket and key.
- Other storages (S3, Google Drive, OneDrive and the rest of the Phase 1 list) plug into `WorkspaceStorage` later, each
  with its own mock.
- Moving earlier files to a new bucket is not done; they stay where they are.
- V33 is a migration: it waits for the owner's go to apply.

## Update, 2026-11-29: connecting in three steps

The owner asked for a friendlier connection that picks the bucket after the key, and for the access key ID to show
only its last 4 characters like the secret (mock `App/mocks/r2-connect-v1`). The dialog now asks for the key first,
pasted as Cloudflare shows it once or typed, and checks it with ListBuckets. A key that sees every bucket lists them to
pick from; a key made for one bucket can't list (R2 answers AccessDenied), so the person types the bucket's name and
ConXist checks it with HeadBucket. A key R2 doesn't know (`InvalidAccessKeyId`, `SignatureDoesNotMatch`) is refused
as `storage.r2-bad-key`. The folder comes last, starting on `conxist/`, and Connect runs the same write, read and remove
check. The storage view returns `accessKeyEnding` instead of the access key ID. No migration.

