-- Owner, 2026-11-29 (ADR 0037): agents may use the workspace's own storage as a tool.

-- How much agents may write to storage in one run, beside the other run limits (ADR 0023). Rows saved before keep
-- ConXist's defaults: 1 MB per file, 20 files per run.
alter table workspace_run_limits
    add column max_write_megabytes integer not null default 1 check (max_write_megabytes between 1 and 25),
    add column max_writes          integer not null default 20 check (max_writes between 0 and 100);

-- Which storage tools the workspace lets agents use. No row: List files and Read a file, the two that only read.
-- Writing and deleting are ticked by a person after a warning (ADR 0022).
create table storage_agent_tools (
    workspace_id uuid        primary key,
    tools        text[]      not null,
    updated_at   timestamptz not null
);

-- The folders of the workspace's own folder in its storage that agents may reach: the most any agent gets; each agent
-- picks its own inside them. A path is relative to {folder}{workspace}/ and ends in '/'. A source's folder can only be
-- read. No row: no agent reaches anything. Like other modules' tables, no foreign key into the workspaces module.
create table storage_agent_folders (
    workspace_id uuid        not null,
    path         text        not null check (length(path) between 2 and 901 and right(path, 1) = '/'),
    writable     boolean     not null,
    added_at     timestamptz not null,
    primary key (workspace_id, path)
);
