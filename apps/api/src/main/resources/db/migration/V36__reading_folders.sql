-- Agents can read (ADR 0038): a folder of the workspace's storage whose files ConXist reads, so agents can use their
-- text. An upload source holds what it read; reading = false once a person turned it off (the source stays, empty).
-- The folder is relative to the workspace's own folder and ends in '/', such as 'contracts/'.
create table reading_folders (
    source_id    uuid        primary key,
    workspace_id uuid        not null,
    folder       text        not null check (length(folder) between 2 and 900 and folder like '%/'),
    reading      boolean     not null,
    changed_at   timestamptz not null,
    unique (workspace_id, folder),
    foreign key (workspace_id, source_id) references sources (workspace_id, id)
);

-- Each upload source so far keeps its files in its own folder, named by its id, and agents read all of them.
insert into reading_folders (source_id, workspace_id, folder, reading, changed_at)
select id, workspace_id, id::text || '/', true, added_at from sources where provider = 'UPLOAD';
