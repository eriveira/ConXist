-- Flow runs (ADR 0054): each run of a flow, what each box did, and the run's log. A run keeps the drawing it ran, so it
-- still shows on the canvas after the flow changes. What came from customer data (the answers, what the run ran on, and
-- each log line's details, which can name files) is sealed with the secrets key (ADR 0004). Runs are kept 90 days.

create table flow_runs (
    id           uuid        primary key,
    workspace_id uuid        not null,
    flow_id      uuid        not null references flows (id) on delete cascade,
    -- RUNNING, DONE, FAILED or STOPPED. A run RUNNING when the API starts was cut short by a restart: it becomes STOPPED.
    status       text        not null check (status in ('RUNNING', 'DONE', 'FAILED', 'STOPPED')),
    -- BY_HAND for now; automatic starts come later.
    started_by   text        not null,
    started_at   timestamptz not null,
    ended_at     timestamptz,
    -- The drawing as it ran (see JsonFlowGraphs), and what each box was called then.
    graph        jsonb       not null,
    labels       jsonb       not null,
    -- What the run ran on, such as the newest meeting's title: sealed.
    ran_on       bytea
);
create index flow_runs_flow_idx on flow_runs (workspace_id, flow_id, started_at desc);
-- One run of a flow at a time.
create unique index flow_runs_one_running_uq on flow_runs (flow_id) where status = 'RUNNING';

create table flow_box_runs (
    run_id       uuid        not null references flow_runs (id) on delete cascade,
    box_id       text        not null,
    -- WAITING, RUNNING, DONE, FAILED or NOT_RUN.
    state        text        not null check (state in ('WAITING', 'RUNNING', 'DONE', 'FAILED', 'NOT_RUN')),
    started_at   timestamptz,
    ended_at     timestamptz,
    -- What an agent box gave the next one, sealed. A source's text is not kept: it stays where it came from.
    answer       bytea,
    -- Why it failed, as a stable code, and in words that can name a file: sealed.
    failure      text,
    message      bytea,
    tool_calls   integer     not null default 0,
    primary key (run_id, box_id)
);

create table flow_run_events (
    run_id       uuid        not null references flow_runs (id) on delete cascade,
    seq          integer     not null,
    at           timestamptz not null,
    box_id       text,
    kind         text        not null,
    -- The event's details as JSON, sealed: a tool's name, a count, a file's path.
    detail       bytea,
    primary key (run_id, seq)
);
