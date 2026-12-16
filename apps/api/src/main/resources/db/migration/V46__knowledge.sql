-- Knowledge search (ADR 0070): the workspace's kept meetings cut into passages, each with its words sealed and its
-- vector from the workspace's embedding model, so agents, Tuga and people can find the passages closest to a question.
-- Needs the pgvector extension: the database image is pgvector/pgvector:pg16 (compose, tests, CI).
create extension if not exists vector;

-- What a workspace set in Settings, Knowledge. No row = the defaults.
create table knowledge_settings (
    workspace_id    uuid        primary key,
    model           text        not null,
    passage_tokens  integer     not null,
    overlap_turns   integer     not null,
    results         integer     not null,
    lowest_match    double precision        not null,
    title_in_front  boolean     not null,
    revision        bigint      not null,
    updated_at      timestamptz not null
);

-- Sources a workspace does not search. No row = searched.
create table knowledge_sources_off (
    workspace_id uuid not null,
    source_id    uuid not null,
    primary key (workspace_id, source_id)
);

-- One row per meeting ConXist indexed, or tried to: with which recipe (model and cut), and why it failed if it did.
create table knowledge_documents (
    workspace_id uuid        not null,
    document_id  uuid        not null,
    source_id    uuid        not null,
    recipe       text        not null,
    failures     integer     not null default 0,
    problem      text,
    indexed_at   timestamptz not null,
    primary key (workspace_id, document_id)
);

-- The passages: where each is in its meeting, its words sealed (context: workspace and passage id), and its vector.
create table knowledge_passages (
    id           uuid        primary key,
    workspace_id uuid        not null,
    source_id    uuid        not null,
    document_id  uuid        not null,
    ordinal      integer     not null,
    starts_at    text        not null,
    ends_at      text        not null,
    model        text        not null,
    text_sealed  bytea       not null,
    embedding    vector(1536) not null
);

create index knowledge_passages_document on knowledge_passages (workspace_id, document_id);
create index knowledge_passages_model on knowledge_passages (workspace_id, model);
