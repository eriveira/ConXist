-- Owner, 2026-11-30 (ADR 0040): each of ConXist's own tools can be switched on or off for agents and for Tuga.

-- The meeting tools' switches, by tool (LIST_SOURCES, LIST_MEETINGS, GET_TRANSCRIPT). No row: on for both, as before.
-- Like other modules' tables, no foreign key into the workspaces module.
create table conxist_tool_switches (
    workspace_id uuid        not null,
    tool         varchar(40) not null,
    for_agents   boolean     not null,
    for_tuga     boolean     not null,
    updated_at   timestamptz not null,
    primary key (workspace_id, tool)
);

-- The storage tools Tuga may read with (list_files, read_file; Tuga never writes). No row: none, so Tuga reads no
-- storage until a person turns it on. It reads the folders agents may reach (storage_agent_folders).
create table storage_tuga_tools (
    workspace_id uuid        primary key,
    tools        text[]      not null check (tools <@ array['list_files', 'read_file']::text[]),
    updated_at   timestamptz not null
);
