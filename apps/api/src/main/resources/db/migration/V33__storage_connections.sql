-- Owner, 2026-11-29 (ADR 0033): a workspace keeps its files in the storage it connects, starting with Cloudflare R2.
-- One row per workspace at most: switching storage replaces the row, and files kept before stay where they are. The
-- secret access key is stored only encrypted (ADR 0004), bound to its row; only its last 4 characters are in the clear.
-- Like other modules' tables, no foreign key into the workspaces module (ADR 0002).

create table storage_connections (
    id             uuid        primary key,
    workspace_id   uuid        not null unique,
    kind           text        not null check (kind = 'R2'),
    account_id     text        not null check (account_id ~ '^[0-9a-f]{32}$'),
    bucket         text        not null check (bucket ~ '^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$'),
    folder         text        not null check (length(folder) <= 201),
    access_key_id  text        not null check (length(access_key_id) between 16 and 128),
    secret_ending  text        not null check (length(secret_ending) = 4),
    secret_sealed  bytea       not null,
    added_at       timestamptz not null,
    checked_at     timestamptz not null
);
