-- Flow versions (ADR 0057): Publish keeps the drawing as the flow's next numbered version, and the newest one is live:
-- what Run now runs by default and what automatic starts will run. The draft stays in flows.draft. A run says which
-- version it ran, or null for the draft. Nothing here is customer data: drawings name boxes, and the note is the
-- person's own words about the change.

-- A version belongs to its flow's workspace: the key below ties both, so no version can sit under another workspace.
alter table flows add constraint flows_id_workspace_uq unique (id, workspace_id);

create table flow_versions (
    flow_id      uuid        not null,
    workspace_id uuid        not null,
    number       integer     not null check (number > 0),
    graph        jsonb       not null,
    note         text        not null default '',
    published_at timestamptz not null,
    primary key (flow_id, number),
    foreign key (flow_id, workspace_id) references flows (id, workspace_id) on delete cascade
);
create index flow_versions_workspace_idx on flow_versions (workspace_id, flow_id, number desc);

-- Runs before versions ran the draft. A run names only a version its flow has; both go with the flow.
alter table flow_runs add column version integer;
alter table flow_runs add constraint flow_runs_version_fk
    foreign key (flow_id, version) references flow_versions (flow_id, number) on delete cascade;
