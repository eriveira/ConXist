-- Owner, 2026-11-30 (ADR 0041): Tuga may write and delete files, only in folders a person designates, and only after
-- the person presses Write it or Delete it in the chat for each change.

-- Tuga's storage tools may now hold write_file and delete_file too (V37 kept them to the read tools).
alter table storage_tuga_tools drop constraint if exists storage_tuga_tools_tools_check;
alter table storage_tuga_tools add constraint storage_tuga_tools_tools_check
    check (tools <@ array['list_files', 'read_file', 'write_file', 'delete_file']::text[]);

-- The folders Tuga may write in: only a folder agents may write to, never a source's (checked by the code). Off to
-- start; a folder that stops being writable stops being Tuga's too.
alter table storage_agent_folders add column tuga_writable boolean not null default false;
alter table storage_agent_folders add constraint storage_agent_folders_tuga_writable_check
    check (not tuga_writable or writable);
