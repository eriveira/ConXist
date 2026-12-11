-- No versions (ADR 0066, owner 2026-12-11): an agent, a skill and a flow are each one saved definition, and what is
-- saved is what runs. Each keeps the definition people edited (the draft); published versions, their numbers and the
-- version a flow run ran are dropped. Agent and flow JSON still name pinned versions until each is next saved; the
-- readers ignore those numbers.

alter table flow_runs drop constraint flow_runs_version_fk;
alter table flow_runs drop column version;
drop table flow_versions;
alter table flows drop constraint flows_id_workspace_uq;
alter table flows rename column draft to graph;

drop table agent_versions;
alter table agents drop column published_version;
alter table agents drop column draft_published;
alter table agents rename column draft to definition;

drop table skill_versions;
alter table skills drop column published_version;
alter table skills drop column draft_published;
alter table skills rename column draft to definition;
