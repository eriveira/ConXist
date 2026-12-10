-- Sign-in (ADR 0063): the people who sign in, how each signs in, and which workspaces each belongs to.

-- The people module's tables. Name and email are personal data, sealed with CONXIST_SECRETS_KEY and bound to the row
-- (ADR 0004); the email is found by its keyed fingerprint (HMAC-SHA256 of the lowercased address), never stored plain.
create table people (
    id             uuid        primary key,
    name_sealed    bytea       not null,
    email_sealed   bytea       not null,
    email_hash     bytea       not null unique check (length(email_hash) = 32),
    created_at     timestamptz not null,
    last_signed_in timestamptz not null
);

-- One row for each provider account a person signs in with; the provider's subject id never changes.
create table person_sign_ins (
    provider  text not null check (provider in ('GOOGLE', 'MICROSOFT')),
    subject   text not null check (length(subject) between 1 and 255),
    person_id uuid not null references people (id),
    primary key (provider, subject)
);

-- The workspaces module's table. Like workspace_sources it has no foreign key into another module's tables.
create table workspace_members (
    workspace_id uuid        not null references workspaces (id),
    person_id    uuid        not null,
    role         text        not null check (role in ('OWNER')),
    added_at     timestamptz not null,
    primary key (workspace_id, person_id)
);
create index workspace_members_person on workspace_members (person_id);
