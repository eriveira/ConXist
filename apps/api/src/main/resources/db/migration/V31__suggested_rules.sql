-- Owner, 2026-11-29 (ADR 0031): a workspace's Guardrails rules and Tuga's writing rules start with ConXist's suggested
-- rules instead of nothing. A null keeps the workspace on ConXist's suggestions (and their updates) until it saves its
-- own text; an empty text means it chose no rules. Workspaces that never wrote any rules move to the suggestions.

alter table workspace_guardrails alter column rules drop not null;
update workspace_guardrails set rules = null where rules = '';

alter table tuga_drafting alter column writing_rules drop default;
alter table tuga_drafting alter column writing_rules drop not null;
update tuga_drafting set writing_rules = null where writing_rules = '';
