-- Flows (ADR 0043): a workspace's flows, each a drawing of boxes joined by lines that a person edits on a canvas. This
-- first slice keeps only the drawing; running it comes next. Like agents, there is no foreign key into another module's
-- tables (ADR 0002): the agents a drawing names are checked when it is read.

create table flows (
    id           uuid        primary key,
    workspace_id uuid        not null,
    name         text        not null check (length(name) between 1 and 60),
    description  text        not null default '' check (length(description) <= 500),
    -- The drawing as JSON (see JsonFlowGraphs): boxes with their place and settings, and the lines between them.
    draft        jsonb       not null,
    -- Goes up by one on every change, so two tabs editing the same flow cannot overwrite each other.
    revision     bigint      not null check (revision >= 1),
    created_at   timestamptz not null,
    updated_at   timestamptz not null
);
create unique index flows_name_uq on flows (workspace_id, lower(name));
create index flows_workspace_idx on flows (workspace_id, updated_at desc);
