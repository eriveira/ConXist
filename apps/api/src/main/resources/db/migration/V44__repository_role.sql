-- Owner, 2026-12-11 (ADR 0065): one connection plays several roles, and Repository is one of them. The Atlassian
-- connection a workspace already has keeps its Jira and Confluence tools and reads Bitbucket too, instead of moving to
-- Bitbucket's address (ADR 0062). A server added before roles keeps all four null; once set, all four are set and at
-- least one is true. A GitHub or Bitbucket connection that played Source plays Repository: the code reads it so.

alter table mcp_servers add column plays_repository boolean;

update mcp_servers set plays_repository = false where plays_source is not null;

alter table mcp_servers
    drop constraint mcp_servers_roles,
    add constraint mcp_servers_roles check (
        (plays_source is null and plays_repository is null and plays_storage is null and plays_tool is null)
        or (plays_source is not null and plays_repository is not null and plays_storage is not null
            and plays_tool is not null
            and (plays_source or plays_repository or plays_storage or plays_tool)));
