-- Owner, 2026-11-29 (ADR 0029): Tuga drafts agents and skills from a short brief, and Settings › Tuga › Assisted
-- creation sets how. A workspace may turn drafting off, pick the model it drafts on (none: Tuga's own model), choose what
-- Tuga may draft, add its own writing rules, and replace ConXist's writing guide with its own version after a warning,
-- and restore it; an empty guide means ConXist's current one. Nothing of a draft is kept until a person creates it. No
-- foreign key into the workspaces module (ADR 0002); a deleted workspace's row goes with its other runs data.

create table tuga_drafting (
    workspace_id      uuid        primary key,
    enabled           boolean     not null,
    provider          text,
    model             text,
    effort            text        check (effort in ('LOW', 'MEDIUM', 'HIGH')),
    draft_agents      boolean     not null,
    draft_skills      boolean     not null,
    writing_rules     text        not null default '' check (char_length(writing_rules) <= 2000),
    guide             text        not null default '' check (char_length(guide) <= 6000),
    guide_changed_at  timestamptz,
    updated_at        timestamptz not null,
    revision          bigint      not null,
    constraint tuga_drafting_model_all_or_none
        check ((provider is null) = (model is null) and (provider is null) = (effort is null)),
    constraint tuga_drafting_guide_changed_at_with_edited_guide check ((guide = '') = (guide_changed_at is null))
);
