-- Gates that work (ADR 0059): a run waits at a gate until a person approves, edits then approves, or rejects what came
-- in, or until the gate's time runs out. While it waits nothing runs and no thread waits with it: the run is WAITING,
-- and it stays WAITING through a restart.

alter table flow_runs drop constraint flow_runs_status_check;
alter table flow_runs add constraint flow_runs_status_check
    check (status in ('RUNNING', 'WAITING', 'DONE', 'FAILED', 'STOPPED'));
-- One run of a flow at a time, a waiting one included.
drop index flow_runs_one_running_uq;
create unique index flow_runs_one_running_uq on flow_runs (flow_id) where status in ('RUNNING', 'WAITING');
-- When it started waiting, and how long it waited before, so its working time shows apart from its waiting time.
alter table flow_runs add column waiting_since timestamptz;
alter table flow_runs add column waited_ms bigint not null default 0;

-- ASKING: a gate waiting for a person.
alter table flow_box_runs drop constraint flow_box_runs_state_check;
alter table flow_box_runs add constraint flow_box_runs_state_check
    check (state in ('WAITING', 'RUNNING', 'ASKING', 'DONE', 'FAILED', 'NOT_RUN'));

-- A gate check's workspace is its run's: kept on the check for the Waiting for approval list, and tied to the run's.
alter table flow_runs add constraint flow_runs_id_workspace_uq unique (id, workspace_id);

create table flow_gate_checks (
    run_id       uuid        not null,
    box_id       text        not null,
    workspace_id uuid        not null,
    asked_at     timestamptz not null,
    waits_until  timestamptz not null,
    -- Null while it waits; then APPROVED, REJECTED, EXPIRED (no one answered in time) or CANCELLED (the run stopped).
    decision     text        check (decision in ('APPROVED', 'REJECTED', 'EXPIRED', 'CANCELLED')),
    -- The text a person edited before approving, and why they rejected it: customer data, sealed.
    answer       bytea,
    reason       bytea,
    decided_at   timestamptz,
    primary key (run_id, box_id),
    foreign key (run_id, workspace_id) references flow_runs (id, workspace_id) on delete cascade,
    check (waits_until > asked_at),
    check ((decision is null) = (decided_at is null)),
    check (answer is null or decision = 'APPROVED'),
    check (reason is null or decision = 'REJECTED')
);
-- What waits for a person in a workspace, and what runs out of time.
create index flow_gate_checks_waiting_idx on flow_gate_checks (workspace_id, asked_at) where decision is null;
create index flow_gate_checks_until_idx on flow_gate_checks (waits_until) where decision is null;
